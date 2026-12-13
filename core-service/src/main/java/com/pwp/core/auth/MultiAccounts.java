package com.pwp.core.auth;

import com.pwp.api.moderation.TicketRules;
import com.pwp.api.security.LoginLockout;
import com.pwp.api.security.MultiAccount;
import com.pwp.api.security.MultiAccount.Decision;
import com.pwp.api.security.MultiAccount.Signals;
import com.pwp.api.security.MultiAccount.Where;
import com.pwp.core.CoreApplication;
import com.pwp.core.db.AccountRepository;
import com.pwp.core.db.DatabaseManager;
import com.pwp.core.db.PlayerRepository;
import com.pwp.core.db.ReportRepository;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Мультиаккаунты — одна служба связей (решение владельца 13.12.2026): собирает сигналы (устройство, адрес, связь с
 * баном), спрашивает правило {@link MultiAccount#decide} и делает то, что оно сказало: отказ — причина игроку без
 * чужих ников; пометка — строка {@code player_logs} «multiaccount»; связь с баном — автообращение модераторам
 * ({@code player_reports}, причина {@code multiaccount}). Автобана нет. Один код для регистрации,
 * {@code anticheat/init} и {@code ban-check}. Новых личных данных не хранит: только то, что уже было (HWID, адреса).
 */
public final class MultiAccounts {
    private MultiAccounts() {}

    private static final Logger LOG = LoggerFactory.getLogger(MultiAccounts.class);

    /** Причина обращения в модерацию (подпись — admin.html и lang игры). */
    public static final String REPORT_REASON = "multiaccount";

    /** Что служба читает из базы — шов для тестов. */
    public interface Store {
        /** Аккаунты, известные на устройстве (история HWID, сессии античита, регистрации). */
        List<String> onDevice(String hwid) throws Exception;

        /** Аккаунты с адреса: доверенные адреса, последний вход (адрес как есть) и регистрации (адрес группой). */
        List<String> onIp(String ip, String ipGroup) throws Exception;

        /** Кто из списка сейчас в бане. */
        Set<String> banned(Collection<String> uuids) throws Exception;

        boolean hwidBanned(String hwid) throws Exception;

        boolean exempt(String uuid, String hwid) throws Exception;

        void flag(String uuid, String ip, String note) throws Exception;

        void report(String uuid, String nickname, String note, String server) throws Exception;
    }

    public static volatile Store store = new Db();

    /**
     * Проверка в одном из трёх мест.
     *
     * @param uuid аккаунт (null — регистрация: аккаунта ещё нет)
     * @param nickname ник для обращения (при регистрации — будущий ник)
     * @param hwid устройство (пусто — сайт и сервер не знают)
     * @param ip адрес (пусто — неизвестен)
     */
    public static Decision check(Where where, String uuid, String nickname, String hwid, String ip) {
        String h = hwid == null ? "" : hwid.trim();
        String a = ip == null ? "" : ip.trim();
        try {
            Store s = store;
            Signals sig = signals(s, uuid, h, a);
            Decision d = MultiAccount.decide(sig, where, perDevice());
            if (d.verdict() != MultiAccount.Verdict.ALLOW) {
                String note = where.name().toLowerCase(Locale.ROOT) + ": " + d.verdict().name().toLowerCase(Locale.ROOT)
                        + (d.note().isEmpty() ? "" : " — " + d.note());
                if (uuid != null) s.flag(uuid, a, note);
                if (d.report()) s.report(uuid, nickname, note, where == Where.SERVER_JOIN ? "game" : "core");
            }
            return d;
        } catch (Exception e) {
            // база недоступна — не запираем всех: вход как раньше, причина в журнале
            LOG.warn("Проверка мультиаккаунта не прошла ({} {}): {}", where, uuid, e.toString());
            return new Decision(MultiAccount.Verdict.ALLOW, null, false, "");
        }
    }

    static Signals signals(Store s, String uuid, String hwid, String ip) throws Exception {
        List<String> dev = hwid.isEmpty() ? List.of() : s.onDevice(hwid);
        boolean known = uuid != null && dev.stream().anyMatch(u -> u.equalsIgnoreCase(uuid));
        List<String> otherDev = others(dev, uuid);
        List<String> otherIp = ip.isEmpty() ? new ArrayList<>() : others(s.onIp(ip, LoginLockout.ipGroup(ip)), uuid);
        otherIp.removeIf(u -> otherDev.stream().anyMatch(d -> d.equalsIgnoreCase(u))); // устройство важнее
        Set<String> all = new HashSet<>(otherDev);
        all.addAll(otherIp);
        Set<String> banned = all.isEmpty() ? Set.of() : s.banned(all);
        boolean bannedDev = (!hwid.isEmpty() && s.hwidBanned(hwid)) || otherDev.stream().anyMatch(banned::contains);
        boolean bannedIp = otherIp.stream().anyMatch(banned::contains);
        boolean exempt = uuid != null && !hwid.isEmpty() && !otherDev.isEmpty() && s.exempt(uuid, hwid);
        return new Signals(otherDev.size(), known, exempt, otherIp.size(), bannedDev, bannedIp);
    }

    private static List<String> others(List<String> list, String uuid) {
        List<String> out = new ArrayList<>();
        for (String u : list) {
            if (u == null || u.isEmpty() || (uuid != null && u.equalsIgnoreCase(uuid))) continue;
            if (out.stream().noneMatch(x -> x.equalsIgnoreCase(u))) out.add(u.toLowerCase(Locale.ROOT));
        }
        return out;
    }

    static int perDevice() {
        CoreApplication.Config c = CoreApplication.config;
        return c == null || c.account == null ? com.pwp.api.security.AccountLimits.DEFAULT_PER_DEVICE : c.account.perDevice;
    }

    /** Пары «аккаунт|сеть», проверенные на входе в сервер недавно: ban-check приходит каждые ~20 с. */
    private static final Map<String, Long> JOIN_SEEN = new LinkedHashMap<>(256, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Long> e) {
            return size() > 20_000;
        }
    };

    static final long JOIN_RECHECK_MS = 6 * 3600_000L;

    /**
     * Вход на игровой сервер ({@code ban-check}): адрес подключения и последнее устройство аккаунта — только пометка
     * и обращение при связи с баном, без кика. Повторно ту же пару проверяет не чаще раза в {@link #JOIN_RECHECK_MS}.
     */
    public static void serverJoin(String uuid, String nickname, String ip) {
        if (uuid == null || uuid.isEmpty()) return;
        String a = ip == null ? "" : ip.trim();
        String key = uuid.toLowerCase(Locale.ROOT) + "|" + LoginLockout.ipGroup(a);
        long now = System.currentTimeMillis();
        synchronized (JOIN_SEEN) {
            Long at = JOIN_SEEN.get(key);
            if (at != null && now - at < JOIN_RECHECK_MS) return;
            JOIN_SEEN.put(key, now);
        }
        String hwid = "";
        try {
            hwid = lastDevice(uuid);
        } catch (Exception e) {
            LOG.warn("Мультиаккаунт: устройство {} не прочитано: {}", uuid, e.toString());
        }
        check(Where.SERVER_JOIN, uuid, nickname, hwid, a);
    }

    /** Для тестов: забыть недавние проверки входа. */
    static void resetJoins() {
        synchronized (JOIN_SEEN) {
            JOIN_SEEN.clear();
        }
    }

    /** Текст игроку (лаунчер, сайт — по коду; здесь — русский для anticheat/init). Ники других не называются. */
    public static String playerText(String reason) {
        if (MultiAccount.BANNED_LINK.equals(reason))
            return "Вход с этого компьютера закрыт: он связан с заблокированным аккаунтом. Если это ошибка — напишите в поддержку.";
        return "На этом компьютере уже есть аккаунт PWP. Один игрок — один аккаунт. Если это ошибка — напишите в поддержку.";
    }

    // ---------------------------------------------------------------- исключения «один компьютер на двоих»

    /** Исключение на пару аккаунт–устройство (выдаёт персонал с причиной; в журнале действий и player_logs). */
    public static void exempt(String uuid, String hwid, String reason, String by) throws SQLException {
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "INSERT INTO multiaccount_exemptions (player_uuid, hwid, reason, granted_by, created_at) VALUES (?, ?, ?, ?, ?) "
                             + "ON DUPLICATE KEY UPDATE reason = VALUES(reason), granted_by = VALUES(granted_by), created_at = VALUES(created_at)")) {
            ps.setString(1, uuid);
            ps.setString(2, hwid);
            ps.setString(3, reason);
            ps.setString(4, by);
            ps.setLong(5, System.currentTimeMillis());
            ps.executeUpdate();
        }
    }

    /** Последнее устройство аккаунта: история HWID, потом сессии античита, потом поле игрока. Пусто — не знаем. */
    public static String lastDevice(String uuid) throws SQLException {
        String[] q = {
            "SELECT hwid FROM hwid_history WHERE account_uuid = ? ORDER BY id DESC LIMIT 1",
            "SELECT hwid FROM anticheat_sessions WHERE player_uuid = ? AND hwid IS NOT NULL ORDER BY created_at DESC LIMIT 1",
            "SELECT hwid FROM players WHERE uuid = ?"
        };
        try (Connection c = DatabaseManager.getConnection()) {
            for (String sql : q) {
                try (PreparedStatement ps = c.prepareStatement(sql)) {
                    ps.setString(1, uuid);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next() && rs.getString(1) != null && !rs.getString(1).isEmpty()) return rs.getString(1);
                    }
                }
            }
        }
        return "";
    }

    // ---------------------------------------------------------------- карточка модератора

    /**
     * «Связанные аккаунты» для карточки модератора: по устройству, по адресу и связь с баном; как и когда связаны.
     * Только персоналу с правом античита (сам HWID и адреса в карточку не идут — только откуда связь и когда).
     */
    public static List<Map<String, Object>> linked(String uuid) throws SQLException {
        Map<String, Map<String, Object>> by = new LinkedHashMap<>();
        try (Connection c = DatabaseManager.getConnection()) {
            // устройство: общий HWID в истории входов, сессиях античита или регистрациях
            add(c, by, uuid, "device", "hwid_history",
                    "SELECT h2.account_uuid, MIN(h2.created_at) FROM hwid_history h1 JOIN hwid_history h2 "
                            + "ON h2.hwid = h1.hwid AND h2.account_uuid <> h1.account_uuid WHERE h1.account_uuid = ? GROUP BY h2.account_uuid");
            add(c, by, uuid, "device", "anticheat",
                    "SELECT a2.player_uuid, MIN(a2.created_at) FROM anticheat_sessions a1 JOIN anticheat_sessions a2 "
                            + "ON a2.hwid = a1.hwid AND a2.player_uuid <> a1.player_uuid WHERE a1.player_uuid = ? AND a1.hwid <> '' GROUP BY a2.player_uuid");
            add(c, by, uuid, "device", "registration",
                    "SELECT r2.player_uuid, MIN(r2.created_at) FROM account_registrations r1 JOIN account_registrations r2 "
                            + "ON r2.hwid = r1.hwid AND r2.player_uuid <> r1.player_uuid WHERE r1.player_uuid = ? AND r1.hwid <> '' GROUP BY r2.player_uuid");
            // адрес: доверенные адреса (входы), регистрации с одной сети
            add(c, by, uuid, "ip", "login",
                    "SELECT t2.player_uuid, MIN(t2.created_at) FROM trusted_ips t1 JOIN trusted_ips t2 "
                            + "ON t2.ip = t1.ip AND t2.player_uuid <> t1.player_uuid WHERE t1.player_uuid = ? GROUP BY t2.player_uuid");
            add(c, by, uuid, "ip", "registration",
                    "SELECT r2.player_uuid, MIN(r2.created_at) FROM account_registrations r1 JOIN account_registrations r2 "
                            + "ON r2.ip = r1.ip AND r2.player_uuid <> r1.player_uuid WHERE r1.player_uuid = ? AND r1.ip <> '' GROUP BY r2.player_uuid");
            if (by.isEmpty()) return List.of();
            // ник, бан, исключение
            for (Map.Entry<String, Map<String, Object>> e : by.entrySet()) {
                try (PreparedStatement ps = c.prepareStatement(
                        "SELECT nickname, is_banned, banned_until FROM players WHERE uuid = ?")) {
                    ps.setString(1, e.getKey());
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            e.getValue().put("nickname", rs.getString(1));
                            Timestamp until = rs.getTimestamp(3);
                            e.getValue().put("banned", rs.getBoolean(2)
                                    && (until == null || until.after(new java.util.Date())));
                        }
                    }
                }
            }
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT reason, granted_by, created_at FROM multiaccount_exemptions WHERE player_uuid = ? ORDER BY created_at DESC LIMIT 1")) {
                ps.setString(1, uuid);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        Map<String, Object> ex = new LinkedHashMap<>();
                        ex.put("kind", "exemption");
                        ex.put("reason", rs.getString(1));
                        ex.put("by", rs.getString(2));
                        ex.put("at", rs.getLong(3));
                        List<Map<String, Object>> out = new ArrayList<>(by.values());
                        out.add(ex);
                        return out;
                    }
                }
            }
        }
        return new ArrayList<>(by.values());
    }

    private static void add(Connection c, Map<String, Map<String, Object>> by, String uuid, String how, String source,
            String sql) {
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, uuid);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String other = rs.getString(1);
                    if (other == null || other.isEmpty()) continue;
                    Object t = rs.getObject(2);
                    long at = t instanceof Timestamp ts ? ts.getTime() : t instanceof Number n ? n.longValue()
                            : t instanceof java.time.LocalDateTime l ? Timestamp.valueOf(l).getTime() : 0;
                    Map<String, Object> m = by.computeIfAbsent(other.toLowerCase(Locale.ROOT), k -> {
                        Map<String, Object> x = new LinkedHashMap<>();
                        x.put("kind", "account");
                        x.put("uuid", k);
                        x.put("nickname", "");
                        x.put("banned", false);
                        x.put("links", new ArrayList<Map<String, Object>>());
                        return x;
                    });
                    @SuppressWarnings("unchecked")
                    List<Map<String, Object>> links = (List<Map<String, Object>>) m.get("links");
                    links.add(Map.of("how", how, "source", source, "at", at));
                }
            }
        } catch (SQLException e) {
            LOG.warn("Связанные аккаунты: источник {} недоступен: {}", source, e.toString());
        }
    }

    // ---------------------------------------------------------------- база

    static final class Db implements Store {
        @Override
        public List<String> onDevice(String hwid) throws Exception {
            return AccountRepository.accountsOnDevice(hwid);
        }

        @Override
        public List<String> onIp(String ip, String ipGroup) throws Exception {
            List<String> out = new ArrayList<>();
            try (Connection c = DatabaseManager.getConnection();
                 PreparedStatement ps = c.prepareStatement(
                         "SELECT player_uuid FROM trusted_ips WHERE ip = ? "
                                 + "UNION SELECT uuid FROM players WHERE last_ip = ? "
                                 + "UNION SELECT player_uuid FROM account_registrations WHERE ip = ? LIMIT 200")) {
                ps.setString(1, ip);
                ps.setString(2, ip);
                ps.setString(3, ipGroup);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) out.add(rs.getString(1));
                }
            }
            return out;
        }

        @Override
        public Set<String> banned(Collection<String> uuids) throws Exception {
            Set<String> out = new HashSet<>();
            try (Connection c = DatabaseManager.getConnection();
                 PreparedStatement ps = c.prepareStatement(
                         "SELECT 1 FROM players WHERE uuid = ? AND is_banned = TRUE "
                                 + "AND (banned_until IS NULL OR banned_until > CURRENT_TIMESTAMP)")) {
                for (String u : uuids) {
                    ps.setString(1, u);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) out.add(u);
                    }
                }
            }
            return out;
        }

        @Override
        public boolean hwidBanned(String hwid) throws Exception {
            try (Connection c = DatabaseManager.getConnection();
                 PreparedStatement ps = c.prepareStatement(
                         "SELECT 1 FROM hwid_bans WHERE hwid = ? AND (banned_until IS NULL OR banned_until > CURRENT_TIMESTAMP) LIMIT 1")) {
                ps.setString(1, hwid);
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next();
                }
            }
        }

        @Override
        public boolean exempt(String uuid, String hwid) throws Exception {
            try (Connection c = DatabaseManager.getConnection();
                 PreparedStatement ps = c.prepareStatement(
                         "SELECT 1 FROM multiaccount_exemptions WHERE player_uuid = ? AND hwid = ?")) {
                ps.setString(1, uuid);
                ps.setString(2, hwid);
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next();
                }
            }
        }

        @Override
        public void flag(String uuid, String ip, String note) throws Exception {
            PlayerRepository.log(uuid, "multiaccount", ip, note);
        }

        @Override
        public void report(String uuid, String nickname, String note, String server) throws Exception {
            ReportRepository.Report r = new ReportRepository.Report();
            r.kind = TicketRules.REPORT;
            r.server = server;
            r.reporterUuid = TicketRules.SYSTEM_UUID;
            r.reporterName = "PWP";
            r.targetUuid = uuid == null ? "" : uuid;
            r.targetName = nickname == null ? "" : nickname;
            r.reason = REPORT_REASON;
            r.details = note.length() > TicketRules.TEXT_MAX ? note.substring(0, TicketRules.TEXT_MAX) : note;
            ReportRepository.file(r, System.currentTimeMillis());
        }
    }
}
