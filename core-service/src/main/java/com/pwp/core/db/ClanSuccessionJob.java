package com.pwp.core.db;

import com.pwp.api.social.ClanRules;
import com.pwp.api.social.ClanRules.Role;
import com.pwp.api.social.ClanSuccession;
import com.pwp.api.social.SocialConfig;
import com.pwp.core.social.Presence;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Автопередача главы неактивного клана ({@code docs/CLAN_ROLES_PLAN.md} §1.3), раз в час. Правило —
 * {@link ClanSuccession} (pwp-logic): глава не был в игре {@link SocialConfig#CLAN_LEADER_IDLE_DAYS} дней — главой
 * становится старший из активных; за {@link ClanSuccession#WARN_DAYS} дней главе и заместителям приходит предупреждение
 * ({@code player_inbox}, вид {@code clan}). «Был в игре» — {@code players.last_join} или онлайн сейчас
 * ({@link Presence}). Замороженные кланы не трогаем: их судьбу решает модерация.
 */
public final class ClanSuccessionJob {
    private static final Logger LOG = LoggerFactory.getLogger(ClanSuccessionJob.class);
    /** Вид записи {@code player_inbox}; текст в моде — {@code pwp_core.clan.inbox.<verdict>}. */
    public static final String INBOX_KIND = "clan";

    private ClanSuccessionJob() {}

    /** Запустить раз в час (первый проход — через 5 минут после старта core). */
    public static void start() {
        Executors.newSingleThreadScheduledExecutor(r -> {
                    Thread t = new Thread(r, "clan-succession");
                    t.setDaemon(true);
                    return t;
                })
                .scheduleAtFixedRate(ClanSuccessionJob::runSafe, 5, 60, TimeUnit.MINUTES);
    }

    private static void runSafe() {
        try {
            run(System.currentTimeMillis());
        } catch (Exception e) {
            LOG.warn("Автопередача глав кланов не прошла", e);
        }
    }

    private record Row(String uuid, Role role, long joinedAt, long lastSeen) {}

    /** Один проход по всем действующим кланам. */
    public static synchronized void run(long now) throws SQLException {
        SocialConfig cfg = SocialConfigStore.get();
        int idleDays = cfg.get(SocialConfig.CLAN_LEADER_IDLE_DAYS);
        if (idleDays <= 0) return;
        int activeDays = cfg.get(SocialConfig.CLAN_ACTIVE_DAYS);
        try (Connection c = DatabaseManager.getConnection()) {
            List<long[]> clans = new ArrayList<>();
            try (PreparedStatement ps = c.prepareStatement(
                            "SELECT id, leader_warned_at FROM clans WHERE disbanded = 0 AND frozen = 0");
                    ResultSet rs = ps.executeQuery()) {
                while (rs.next()) clans.add(new long[] {rs.getLong(1), rs.getLong(2)});
            }
            for (long[] cl : clans) clan(c, cl[0], cl[1], now, idleDays, activeDays);
        }
    }

    private static void clan(Connection c, long clanId, long warnedAt, long now, int idleDays, int activeDays)
            throws SQLException {
        List<Row> rows = members(c, clanId, now);
        Row leader = rows.stream().filter(r -> r.role() == Role.LEADER).findFirst().orElse(null);
        if (leader == null) return;
        ClanRepository.Clan clan = ClanRepository.clanById(c, clanId);
        if (clan == null) return;
        if (ClanSuccession.leaderIdle(leader.lastSeen(), now, idleDays)) {
            List<ClanSuccession.Candidate> cand = new ArrayList<>();
            for (Row r : rows) cand.add(new ClanSuccession.Candidate(r.uuid(), r.role(), r.joinedAt(), r.lastSeen()));
            Optional<String> next = ClanSuccession.pick(cand, now, activeDays);
            if (next.isEmpty()) return; // «спящий» клан: активных нет — никого не назначаем
            transfer(c, clan, leader.uuid(), next.get(), now);
            return;
        }
        if (ClanSuccession.shouldWarn(leader.lastSeen(), warnedAt, now, idleDays)) {
            long due = leader.lastSeen() + idleDays * ClanRules.DAY_MS;
            long days = Math.max(1, (due - now + ClanRules.DAY_MS - 1) / ClanRules.DAY_MS);
            ClanRepository.update(c, "UPDATE clans SET leader_warned_at = ? WHERE id = ?", now, clanId);
            for (Row r : rows) {
                if (r.role() == Role.LEADER || r.role() == Role.DEPUTY)
                    inbox(c, r.uuid(), "idle_warn", clan.tag(), "", String.valueOf(days), now);
            }
        }
    }

    private static void transfer(Connection c, ClanRepository.Clan clan, String oldLeader, String newLeader, long now)
            throws SQLException {
        String oldNick = ClanRepository.nick(c, oldLeader);
        String newNick = ClanRepository.nick(c, newLeader);
        ClanRepository.update(c, "UPDATE clan_members SET role = 'OFFICER' WHERE uuid = ?", oldLeader);
        ClanRepository.update(c, "UPDATE clan_members SET role = 'LEADER' WHERE uuid = ?", newLeader);
        ClanRepository.update(
                c, "UPDATE clans SET leader_uuid = ?, leader_warned_at = 0 WHERE id = ?", newLeader, clan.id());
        ClanRepository.history(c, clan.id(), "leader_auto_transfer", oldNick, newNick, now);
        inbox(c, newLeader, "leader", clan.tag(), oldNick, "", now);
        inbox(c, oldLeader, "leader_lost", clan.tag(), newNick, "", now);
        LOG.info("Клан [{}]: глава {} давно не в игре — главой стал {}", clan.tag(), oldNick, newNick);
    }

    /** Бойцы клана с «был в игре» (онлайн — сейчас). */
    private static List<Row> members(Connection c, long clanId, long now) throws SQLException {
        List<Row> out = new ArrayList<>();
        Set<String> uuids = new HashSet<>();
        Map<String, long[]> raw = new HashMap<>();
        Map<String, Role> roles = new HashMap<>();
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT m.uuid, m.role, m.joined_at, COALESCE(UNIX_TIMESTAMP(p.last_join) * 1000, 0) AS seen "
                        + "FROM clan_members m LEFT JOIN players p ON p.uuid = m.uuid WHERE m.clan_id = ?")) {
            ps.setLong(1, clanId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String u = rs.getString(1);
                    uuids.add(u);
                    roles.put(u, Role.of(rs.getString(2)));
                    raw.put(u, new long[] {rs.getLong(3), rs.getLong(4)});
                }
            }
        }
        Set<String> online = new HashSet<>(Presence.online(uuids, now));
        for (String u : uuids) {
            long[] v = raw.get(u);
            out.add(new Row(u, roles.get(u), v[0], online.contains(u) ? now : v[1]));
        }
        return out;
    }

    /** Сообщение игроку при входе: {@code verdict} — событие, {@code subject} — тег, {@code author} — кто. */
    static void inbox(Connection c, String uuid, String verdict, String tag, String author, String text, long now)
            throws SQLException {
        ReportRepository.addInbox(
                c, uuid, 0, INBOX_KIND, ClanRepository.clip(tag, 16), ClanRepository.clip(author, 32), verdict,
                ClanRepository.clip(text, 300), now);
    }
}
