package com.pwp.core.db;

import com.pwp.api.moderation.TicketClaim;
import com.pwp.api.moderation.TicketRules;
import com.pwp.api.security.AccessLevel;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Обращения игроков ({@code player_reports}: жалобы и просьбы о помощи), переписка ({@code report_messages}) и
 * ответы, ждущие игрока ({@code player_inbox}). Лимиты и склейка повторов — {@link TicketRules}.
 */
public final class ReportRepository {
    private ReportRepository() {}

    private static final long HOUR_MS = 3_600_000L;

    public static class Report {
        public long id;
        public String kind = TicketRules.REPORT;
        public String server = "";
        public String reporterUuid = "";
        public String reporterName = "";
        public String targetUuid = "";
        public String targetName = "";
        public String reason = "";
        public String details = "";
        public String status = "open";
        public String handledBy;
        public String claimedBy = "";
        /** Когда взяли или передали выше (0 — никто). */
        public long claimedAt;
        /** Кому передано выше ({@link AccessLevel#name()}, пусто — никому) и почему. */
        public String escalatedTo = "";
        public String escalateReason = "";
        public String verdict = "";
        public int hits = 1;
        public long createdAt;
        public long updatedAt;
        public long closedAt;
    }

    public record Message(long reportId, String author, boolean staff, String text, long at) {}

    public record Filed(TicketRules.Decision decision, long id) {}

    /** Ответ, который игрок ещё не видел. */
    public record Inbox(
            long id, String uuid, long reportId, String kind, String subject, String author, String verdict,
            String text, long createdAt) {}

    // ---------------------------------------------------------------- подача

    /**
     * Новое обращение или дописка в открытое. Синхронизировано: две жалобы одного игрока, пришедшие разом, не должны
     * обе пройти проверку «открытой ещё нет» (core — один процесс).
     */
    public static synchronized Filed file(Report r, long now) throws SQLException {
        try (Connection c = DatabaseManager.getConnection()) {
            boolean system = TicketRules.SYSTEM_UUID.equals(r.reporterUuid);
            boolean help = TicketRules.HELP.equals(r.kind);
            long openId = 0;
            String openSame = "SELECT id FROM player_reports WHERE reporter_uuid = ? AND kind = ? AND status = 'open'"
                    + (help ? "" : " AND target_uuid = ?") + " ORDER BY id DESC LIMIT 1";
            try (PreparedStatement ps = c.prepareStatement(openSame)) {
                ps.setString(1, r.reporterUuid);
                ps.setString(2, r.kind);
                if (!help) ps.setString(3, r.targetUuid);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) openId = rs.getLong(1);
                }
            }
            int messages = openId == 0 ? 0 : count(c, "SELECT COUNT(*) FROM report_messages WHERE report_id = ?", openId);
            int open = count(c, "SELECT COUNT(*) FROM player_reports WHERE reporter_uuid = ? AND status = 'open'",
                    r.reporterUuid);
            int hour = count(c, "SELECT COUNT(*) FROM player_reports WHERE reporter_uuid = ? AND created_at > ?",
                    r.reporterUuid, now - HOUR_MS);
            long closedSame = 0;
            if (!help && !system) {
                try (PreparedStatement ps = c.prepareStatement(
                        "SELECT MAX(closed_at) FROM player_reports WHERE reporter_uuid = ? AND target_uuid = ? "
                                + "AND kind = 'report' AND status = 'closed'")) {
                    ps.setString(1, r.reporterUuid);
                    ps.setString(2, r.targetUuid);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) closedSame = rs.getLong(1);
                    }
                }
            }
            TicketRules.Decision d = TicketRules.decide(
                    system, new TicketRules.Past(openId != 0, messages, open, hour, closedSame), now);
            if (d == TicketRules.Decision.MERGE) {
                merge(c, openId, r, now);
                return new Filed(d, openId);
            }
            if (d != TicketRules.Decision.CREATE) return new Filed(d, openId);
            String sql = "INSERT INTO player_reports (server, reporter_uuid, reporter_name, target_uuid, target_name, "
                    + "reason, details, status, created_at, updated_at, kind) "
                    + "VALUES (?, ?, ?, ?, ?, ?, ?, 'open', ?, ?, ?)";
            try (PreparedStatement ps = c.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
                ps.setString(1, r.server);
                ps.setString(2, r.reporterUuid);
                ps.setString(3, r.reporterName);
                ps.setString(4, r.targetUuid);
                ps.setString(5, r.targetName);
                ps.setString(6, r.reason);
                ps.setString(7, r.details);
                ps.setLong(8, now);
                ps.setLong(9, now);
                ps.setString(10, r.kind);
                ps.executeUpdate();
                try (ResultSet k = ps.getGeneratedKeys()) {
                    return new Filed(d, k.next() ? k.getLong(1) : 0);
                }
            }
        }
    }

    /** Повтор: счётчик, новая причина и сервер; новые подробности — сообщением в ту же переписку. */
    private static void merge(Connection c, long id, Report r, long now) throws SQLException {
        String last = null;
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT text FROM report_messages WHERE report_id = ? AND staff = 0 ORDER BY id DESC LIMIT 1")) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) last = rs.getString(1);
            }
        }
        try (PreparedStatement ps = c.prepareStatement(
                "UPDATE player_reports SET hits = hits + 1, reason = ?, server = ?, updated_at = ? WHERE id = ?")) {
            ps.setString(1, r.reason);
            ps.setString(2, r.server);
            ps.setLong(3, now);
            ps.setLong(4, id);
            ps.executeUpdate();
        }
        if (!r.details.isEmpty() && !r.details.equals(last)) insertMessage(c, id, r.reporterName, false, r.details, now);
    }

    private static void insertMessage(Connection c, long id, String author, boolean staff, String text, long now)
            throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO report_messages (report_id, author_name, staff, text, created_at) VALUES (?, ?, ?, ?, ?)")) {
            ps.setLong(1, id);
            ps.setString(2, author);
            ps.setInt(3, staff ? 1 : 0);
            ps.setString(4, text);
            ps.setLong(5, now);
            ps.executeUpdate();
        }
    }

    // ---------------------------------------------------------------- чтение

    /**
     * Обращения со статусом {@code status} (null — все) и id больше {@code afterId}. Без курсора — новые сверху
     * (очереди F6 и сайта); с курсором — по возрастанию: лента бота забирает по {@code limit} без пропусков (раньше
     * DESC отдавал 50 новейших, курсор прыгал на максимум и более старые новые жалобы терялись).
     */
    public static List<Report> reports(String status, long afterId, int limit) throws SQLException {
        String sql = "SELECT * FROM player_reports WHERE id > ?" + (status == null ? "" : " AND status = ?")
                + (afterId > 0 ? " ORDER BY id ASC LIMIT ?" : " ORDER BY id DESC LIMIT ?");
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            int i = 1;
            ps.setLong(i++, afterId);
            if (status != null) ps.setString(i++, status);
            ps.setInt(i, limit);
            return read(ps);
        }
    }

    /** Последние обращения автора (для экрана «Мои обращения»). */
    public static List<Report> byReporter(String uuid, int limit) throws SQLException {
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT * FROM player_reports WHERE reporter_uuid = ? ORDER BY id DESC LIMIT ?")) {
            ps.setString(1, uuid);
            ps.setInt(2, limit);
            return read(ps);
        }
    }

    /** Сколько раз на игрока жаловались и чем кончалось: {open, closed, action}. */
    public static Map<String, Integer> targetCounts(String uuid) throws SQLException {
        try (Connection c = DatabaseManager.getConnection()) {
            Map<String, Integer> out = new LinkedHashMap<>();
            String base = "SELECT COUNT(*) FROM player_reports WHERE target_uuid = ? AND kind = 'report' AND ";
            out.put("open", count(c, base + "status = 'open'", uuid));
            out.put("closed", count(c, base + "status = 'closed'", uuid));
            out.put("action", count(c, base + "verdict = 'action'", uuid));
            return out;
        }
    }

    public static Map<Long, List<Message>> messages(Collection<Long> ids) throws SQLException {
        Map<Long, List<Message>> out = new LinkedHashMap<>();
        if (ids.isEmpty()) return out;
        String sql = "SELECT * FROM report_messages WHERE report_id IN (" + marks(ids.size()) + ") ORDER BY id";
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            int i = 1;
            for (long id : ids) ps.setLong(i++, id);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Message m = new Message(rs.getLong("report_id"), rs.getString("author_name"),
                            rs.getInt("staff") != 0, rs.getString("text"), rs.getLong("created_at"));
                    out.computeIfAbsent(m.reportId(), k -> new ArrayList<>()).add(m);
                }
            }
        }
        return out;
    }

    private static List<Report> read(PreparedStatement ps) throws SQLException {
        List<Report> out = new ArrayList<>();
        try (ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                Report r = new Report();
                r.id = rs.getLong("id");
                r.kind = rs.getString("kind");
                r.server = rs.getString("server");
                r.reporterUuid = rs.getString("reporter_uuid");
                r.reporterName = rs.getString("reporter_name");
                r.targetUuid = rs.getString("target_uuid");
                r.targetName = rs.getString("target_name");
                r.reason = rs.getString("reason");
                r.details = rs.getString("details");
                r.status = rs.getString("status");
                r.handledBy = rs.getString("handled_by");
                r.claimedBy = rs.getString("claimed_by");
                r.claimedAt = rs.getLong("claimed_at");
                r.escalatedTo = rs.getString("escalated_to");
                r.escalateReason = rs.getString("escalate_reason");
                r.verdict = rs.getString("verdict");
                r.hits = rs.getInt("hits");
                r.createdAt = rs.getLong("created_at");
                r.updatedAt = rs.getLong("updated_at");
                r.closedAt = rs.getLong("closed_at");
                out.add(r);
            }
        }
        return out;
    }

    // ---------------------------------------------------------------- действия модератора и игрока

    /** Игрок дописывает в своё открытое обращение. */
    public static synchronized TicketRules.Decision playerMessage(long id, String uuid, String name, String text, long now)
            throws SQLException {
        try (Connection c = DatabaseManager.getConnection()) {
            if (count(c, "SELECT COUNT(*) FROM player_reports WHERE id = ? AND reporter_uuid = ? AND status = 'open'",
                    id, uuid) == 0) {
                return null;
            }
            if (count(c, "SELECT COUNT(*) FROM report_messages WHERE report_id = ?", id) >= TicketRules.MESSAGES_MAX) {
                return TicketRules.Decision.LIMIT_MESSAGES;
            }
            insertMessage(c, id, name, false, text, now);
            update(c, "UPDATE player_reports SET updated_at = ? WHERE id = ?", now, id);
            return TicketRules.Decision.MERGE;
        }
    }

    /**
     * Ответ модератора: в переписку каждого открытого обращения и авторам во «входящие». Ничьё дело ответивший
     * заодно берёт себе; чужое и переданное выше остаётся за прежним (молча не перехватывается — {@link TicketClaim}).
     */
    public static int reply(Collection<Long> ids, String by, String text, long now) throws SQLException {
        int n = 0;
        try (Connection c = DatabaseManager.getConnection()) {
            for (Report r : open(c, ids)) {
                insertMessage(c, r.id, by, true, text, now);
                update(c, "UPDATE player_reports SET claimed_by = ?, claimed_at = ?, updated_at = ? "
                        + "WHERE id = ? AND claimed_by = ''", by, now, now, r.id);
                update(c, "UPDATE player_reports SET updated_at = ? WHERE id = ?", now, r.id);
                inbox(c, r, by, "", text, now);
                n++;
            }
        }
        return n;
    }

    /**
     * Закрыть пачкой с вердиктом; каждый автор узнаёт итог один раз. Вердикт {@code ""} — тихо (старый вызов веб-модерации
     * без вердикта).
     */
    public static int resolve(Collection<Long> ids, String by, String verdict, String reply, long now)
            throws SQLException {
        int n = 0;
        try (Connection c = DatabaseManager.getConnection()) {
            for (Report r : open(c, ids)) {
                int changed = update(c, "UPDATE player_reports SET status = 'closed', handled_by = ?, closed_at = ?, "
                        + "updated_at = ?, verdict = ? WHERE id = ? AND status = 'open'", by, now, now, verdict, r.id);
                if (changed == 0) continue;
                if (!reply.isEmpty()) insertMessage(c, r.id, by, true, reply, now);
                if (!verdict.isEmpty() || !reply.isEmpty()) inbox(c, r, by, verdict, reply, now);
                n++;
            }
        }
        return n;
    }

    /** Метка «передано старшему» в {@code claimed_by}: {@code escalated:<кто передал>}. */
    public static final String ESCALATED = TicketClaim.ESCALATED;

    /** Что делают с обращением: взять, отпустить, передать выше. */
    public enum ClaimOp {
        TAKE,
        RELEASE,
        ESCALATE
    }

    /** Итог по одному обращению: правило {@link TicketClaim} и чья метка стояла до действия. */
    public record ClaimOutcome(long id, TicketClaim.Result result, String before) {}

    /**
     * «Взять», «Отпустить», «Передать выше» — по правилам {@link TicketClaim}; меняются только обращения, где правило
     * сказало OK. Синхронизировано и с прежней меткой в {@code WHERE}: двое, нажавшие разом, не перепишут друг друга.
     * {@code level} — уровень исполнителя (null — вызов по ключу без уровня: взять можно, передать — модератору).
     */
    public static synchronized List<ClaimOutcome> claim(
            Collection<Long> ids, ClaimOp op, String actor, AccessLevel level, String reason, boolean force, long now)
            throws SQLException {
        List<ClaimOutcome> out = new ArrayList<>();
        try (Connection c = DatabaseManager.getConnection()) {
            for (Report r : open(c, ids)) {
                AccessLevel to = r.escalatedTo == null || r.escalatedTo.isEmpty() ? null : AccessLevel.parse(r.escalatedTo);
                TicketClaim.State st = new TicketClaim.State(r.claimedBy, to);
                TicketClaim.Result res = switch (op) {
                    case TAKE -> TicketClaim.take(st, actor, level == null ? AccessLevel.OWNER : level, force);
                    case RELEASE -> TicketClaim.release(st, actor, force);
                    case ESCALATE -> TicketClaim.escalate(st, actor, level, reason, force);
                };
                if (res.changes()) {
                    int changed = switch (op) {
                        case TAKE -> update(c, "UPDATE player_reports SET claimed_by = ?, claimed_at = ?, updated_at = ? "
                                + "WHERE id = ? AND claimed_by = ?", actor, now, now, r.id, st.claimedBy());
                        case RELEASE -> update(c, "UPDATE player_reports SET claimed_by = '', claimed_at = 0, "
                                + "updated_at = ? WHERE id = ? AND claimed_by = ?", now, r.id, st.claimedBy());
                        case ESCALATE -> update(c, "UPDATE player_reports SET claimed_by = ?, claimed_at = ?, "
                                + "escalated_to = ?, escalate_reason = ?, updated_at = ? WHERE id = ? AND claimed_by = ?",
                                ESCALATED + actor, now, TicketClaim.target(level).name(), reason, now, r.id,
                                st.claimedBy());
                    };
                    if (changed == 0) res = TicketClaim.Result.TAKEN;
                }
                out.add(new ClaimOutcome(r.id, res, st.claimedBy()));
            }
        }
        return out;
    }

    private static List<Report> open(Connection c, Collection<Long> ids) throws SQLException {
        if (ids.isEmpty()) return Collections.emptyList();
        String sql = "SELECT * FROM player_reports WHERE status = 'open' AND id IN (" + marks(ids.size()) + ")";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            int i = 1;
            for (long id : ids) ps.setLong(i++, id);
            return read(ps);
        }
    }

    private static void inbox(Connection c, Report r, String by, String verdict, String text, long now)
            throws SQLException {
        if (TicketRules.SYSTEM_UUID.equals(r.reporterUuid)) return;
        addInbox(c, r.reporterUuid, r.id, r.kind, r.targetName, by, verdict, text, now);
    }

    /** «Ответ ждёт игрока»: жалобы, просьбы о помощи, а также баги и идеи ({@code kind} bug | idea). */
    static void addInbox(Connection c, String uuid, long ticketId, String kind, String subject, String by,
            String verdict, String text, long now) throws SQLException {
        update(c, "INSERT INTO player_inbox (uuid, report_id, kind, subject, author, verdict, text, created_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                uuid, ticketId, kind, subject, by, verdict, text, now);
        // лаунчер игрока (если открыт) покажет «Ответ поддержки» сразу; в игре ответ по-прежнему приходит из inbox
        java.util.Map<String, Object> ev = new java.util.LinkedHashMap<>();
        ev.put("ticket", ticketId);
        ev.put("kind", kind);
        ev.put("subject", subject == null ? "" : subject);
        com.pwp.core.events.EventHub.INSTANCE.publishTo(uuid, "reply", ev);
    }

    /** Забрать непрочитанное для игроков онлайн: выданное помечается доставленным и больше не приходит. */
    public static synchronized List<Inbox> claimInbox(Collection<String> uuids, long now) throws SQLException {
        List<Inbox> out = new ArrayList<>();
        if (uuids.isEmpty()) return out;
        String sql = "SELECT * FROM player_inbox WHERE delivered_at = 0 AND uuid IN (" + marks(uuids.size())
                + ") ORDER BY id LIMIT 100";
        try (Connection c = DatabaseManager.getConnection()) {
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                int i = 1;
                for (String u : uuids) ps.setString(i++, u);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        out.add(new Inbox(rs.getLong("id"), rs.getString("uuid"), rs.getLong("report_id"),
                                rs.getString("kind"), rs.getString("subject"), rs.getString("author"),
                                rs.getString("verdict"), rs.getString("text"), rs.getLong("created_at")));
                    }
                }
            }
            for (Inbox m : out) update(c, "UPDATE player_inbox SET delivered_at = ? WHERE id = ?", now, m.id());
        }
        return out;
    }

    // ---------------------------------------------------------------- мелочи

    private static String marks(int n) {
        return String.join(",", Collections.nCopies(n, "?"));
    }

    private static int count(Connection c, String sql, Object... args) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            bind(ps, args);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

    private static int update(Connection c, String sql, Object... args) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            bind(ps, args);
            return ps.executeUpdate();
        }
    }

    private static void bind(PreparedStatement ps, Object[] args) throws SQLException {
        for (int i = 0; i < args.length; i++) ps.setObject(i + 1, args[i]);
    }
}
