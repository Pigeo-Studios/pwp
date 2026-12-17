package com.pwp.core.db;

import com.pwp.api.social.ChallengeRules;
import com.pwp.api.social.ChallengeRules.State;
import com.pwp.api.social.ClanRules;
import com.pwp.api.social.SocialConfig;
import com.pwp.api.social.TournamentRules;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Вызовы клан на клан ({@code docs/SOCIAL_PLAN.md} §6.3). Принятый вызов — турнир на две команды (формат single,
 * клановый, {@code created_by = challenge}): бойцы входят в команду своего клана в карточке «Турниры», офицер жмёт
 * «Начать», дальше всё как у турнирного матча. Итог турнира вызова не даёт очков сезона и титулов — только рейтинг
 * Elo и опыт ({@link ClanProgress#challengeResult}). Правила — {@link ChallengeRules}.
 */
public final class ClanChallenges {
    private ClanChallenges() {}

    record Challenge(
            long id, long fromClan, long toClan, int teamSize, State state, long tournamentId, long createdAt) {}

    private static SocialConfig cfg() {
        return SocialConfigStore.get();
    }

    private static Challenge row(ResultSet rs) throws SQLException {
        return new Challenge(
                rs.getLong("id"),
                rs.getLong("from_clan"),
                rs.getLong("to_clan"),
                rs.getInt("team_size"),
                State.of(rs.getString("status")),
                rs.getLong("tournament_id"),
                rs.getLong("created_at"));
    }

    static Challenge byId(Connection c, long id) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT * FROM clan_challenges WHERE id = ?")) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? row(rs) : null;
            }
        }
    }

    /** Вызов, которому принадлежит турнир, или null (обычный турнир). */
    static Challenge byTournament(Connection c, long tid) throws SQLException {
        if (tid <= 0) return null;
        try (PreparedStatement ps = c.prepareStatement("SELECT * FROM clan_challenges WHERE tournament_id = ?")) {
            ps.setLong(1, tid);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? row(rs) : null;
            }
        }
    }

    /** Просроченные ожидания — EXPIRED (лениво, при любом обращении). */
    private static void expire(Connection c, long now) throws SQLException {
        ClanRepository.update(
                c,
                "UPDATE clan_challenges SET status = 'EXPIRED', decided_at = ? WHERE status = 'PENDING' AND created_at <= ?",
                now,
                now - cfg().challengeTtlMs());
    }

    private static boolean active(Connection c, long clanId) throws SQLException {
        return ClanRepository.count(
                        c,
                        "SELECT COUNT(*) FROM clan_challenges WHERE (from_clan = ? OR to_clan = ?) "
                                + "AND status IN ('PENDING','ACCEPTED')",
                        clanId,
                        clanId)
                > 0;
    }

    /** Вызвать клан по тегу. Итог — отказ или null. */
    public static synchronized String create(String uuid, String targetTag, int teamSize, long now) throws SQLException {
        try (Connection c = DatabaseManager.getConnection()) {
            expire(c, now);
            long own = ClanRepository.clanOf(c, uuid);
            ClanRules.Role role = own == 0 ? null : ClanRepository.roleOf(c, uuid, own);
            ClanRepository.Clan target = ClanRepository.clanByTag(c, targetTag);
            long tid = target == null ? 0 : target.id();
            String deny = ChallengeRules.createDeny(
                    cfg().on(SocialConfig.CHALLENGES),
                    role,
                    own,
                    tid,
                    own != 0 && active(c, own),
                    tid != 0 && active(c, tid));
            if (deny != null) return deny;
            // замороженный модерацией клан не вызывает и не вызывается
            if (ClanRepository.frozen(c, own) || ClanRepository.frozen(c, tid)) return "clan_frozen";
            ClanRepository.update(
                    c,
                    "INSERT INTO clan_challenges (from_clan, to_clan, team_size, status, created_by, created_at) "
                            + "VALUES (?, ?, ?, 'PENDING', ?, ?)",
                    own,
                    tid,
                    ChallengeRules.teamSize(teamSize),
                    uuid,
                    now);
            String who = ClanRepository.nick(c, uuid);
            ClanRepository.history(c, own, "challenge_sent", who, target.tag(), now);
            ClanRepository.history(c, tid, "challenge_got", who, ClanProgress.tag(c, own), now);
            return null;
        }
    }

    /** Итог ответа: отказ и id турнира (принят) для перехода в карточку «Турниры». */
    public record Answered(String deny, long tournamentId) {}

    /** Принять, отклонить (вызванный клан) или отозвать (вызвавший). */
    public static synchronized Answered answer(String uuid, long id, boolean accept, long now) throws SQLException {
        try (Connection c = DatabaseManager.getConnection()) {
            Challenge ch = byId(c, id);
            if (ch == null) return new Answered("challenge_gone", 0);
            long own = ClanRepository.clanOf(c, uuid);
            int side = own == ch.toClan() ? 1 : own == ch.fromClan() ? -1 : 0;
            ClanRules.Role role = side == 0 ? null : ClanRepository.roleOf(c, uuid, own);
            boolean expired = ChallengeRules.expired(ch.state(), ch.createdAt(), now, cfg().challengeTtlMs());
            String deny = ChallengeRules.answerDeny(ch.state(), expired, side, role, accept);
            if (deny != null) return new Answered(deny, 0);
            if (accept && (ClanRepository.frozen(c, ch.fromClan()) || ClanRepository.frozen(c, ch.toClan())))
                return new Answered("clan_frozen", 0);
            String who = ClanRepository.nick(c, uuid);
            if (!accept) {
                String st = side > 0 ? "DECLINED" : "CANCELLED";
                ClanRepository.update(c, "UPDATE clan_challenges SET status = ?, decided_at = ? WHERE id = ?", st, now, id);
                String kind = side > 0 ? "challenge_declined" : "challenge_cancelled";
                ClanRepository.history(c, ch.fromClan(), kind, who, ClanProgress.tag(c, ch.toClan()), now);
                ClanRepository.history(c, ch.toClan(), kind, who, ClanProgress.tag(c, ch.fromClan()), now);
                return new Answered(null, 0);
            }
            long tid = createTournament(c, ch, uuid, now);
            ClanRepository.update(
                    c,
                    "UPDATE clan_challenges SET status = 'ACCEPTED', tournament_id = ?, decided_at = ? WHERE id = ?",
                    tid,
                    now,
                    id);
            ClanRepository.history(c, ch.fromClan(), "challenge_accepted", who, ClanProgress.tag(c, ch.toClan()), now);
            ClanRepository.history(c, ch.toClan(), "challenge_accepted", who, ClanProgress.tag(c, ch.fromClan()), now);
            return new Answered(null, tid);
        }
    }

    /**
     * Турнир вызова: регистрация открыта, две клановые команды уже заявлены (капитаны — вызвавший и принявший, они же
     * первые в составах).
     */
    private static long createTournament(Connection c, Challenge ch, String acceptedBy, long now) throws SQLException {
        String a = ClanProgress.tag(c, ch.fromClan()), b = ClanProgress.tag(c, ch.toClan());
        String title = ClanRepository.clip("[" + a + "] — [" + b + "]", TournamentRules.TITLE_MAX);
        long tid;
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO tournaments (title, description, format, kind, team_size, max_teams, map_name, mode, "
                        + "starts_at, status, created_by, created_at, updated_at) "
                        + "VALUES (?, '', 'single', 'clan', ?, 2, '', 'micro', 0, 'REGISTRATION', 'challenge', ?, ?)",
                Statement.RETURN_GENERATED_KEYS)) {
            ClanRepository.bind(ps, new Object[] {title, ch.teamSize(), now, now});
            ps.executeUpdate();
            try (ResultSet rs = ps.getGeneratedKeys()) {
                rs.next();
                tid = rs.getLong(1);
            }
        }
        String creator = creator(c, ch.id());
        addTeam(c, tid, a, ch.fromClan(), ClanRepository.clanOf(c, creator) == ch.fromClan() ? creator : null, now);
        addTeam(c, tid, b, ch.toClan(), acceptedBy, now);
        ClanRepository.update(
                c,
                "INSERT INTO tournament_events (tournament_id, kind, text, created_at) VALUES (?, 'challenge', ?, ?)",
                tid,
                title,
                now);
        return tid;
    }

    private static String creator(Connection c, long id) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT created_by FROM clan_challenges WHERE id = ?")) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getString(1) : "";
            }
        }
    }

    /** Команда клана; капитан (если ещё в клане) — сразу в составе. Нет капитана — глава клана. */
    private static void addTeam(Connection c, long tid, String name, long clanId, String captain, long now)
            throws SQLException {
        String cap = captain != null && !captain.isEmpty() ? captain : ClanRepository.clanById(c, clanId).leader();
        long teamId;
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO tournament_teams (tournament_id, name, clan_id, captain_uuid, code, created_at) "
                        + "VALUES (?, ?, ?, ?, '', ?)",
                Statement.RETURN_GENERATED_KEYS)) {
            ClanRepository.bind(ps, new Object[] {tid, name, clanId, cap, now});
            ps.executeUpdate();
            try (ResultSet rs = ps.getGeneratedKeys()) {
                rs.next();
                teamId = rs.getLong(1);
            }
        }
        ClanRepository.update(
                c,
                "INSERT IGNORE INTO tournament_roster (tournament_id, team_id, uuid, joined_at) VALUES (?, ?, ?, ?)",
                tid,
                teamId,
                cap,
                now);
    }

    /** «Начать»: закрыть регистрацию и запустить (лобби поднимет матч, когда обе команды в лобби). */
    public static String start(String uuid, long id, long now) throws SQLException {
        long tid;
        synchronized (ClanChallenges.class) {
            try (Connection c = DatabaseManager.getConnection()) {
                Challenge ch = byId(c, id);
                if (ch == null) return "challenge_gone";
                long own = ClanRepository.clanOf(c, uuid);
                boolean member = own != 0 && (own == ch.fromClan() || own == ch.toClan());
                ClanRules.Role role = member ? ClanRepository.roleOf(c, uuid, own) : null;
                int ready = 0;
                for (TournamentRepository.Team tm : TournamentRepository.teams(c, ch.tournamentId())) {
                    if (TournamentRules.ready(TournamentRepository.roster(c, tm.id()).size(), ch.teamSize())) ready++;
                }
                TournamentRepository.Tournament t = TournamentRepository.get(c, ch.tournamentId());
                if (t != null && t.status() != TournamentRules.Status.REGISTRATION) return "already_started";
                String deny = ChallengeRules.startDeny(ch.state(), member, role, ready);
                if (deny != null) return deny;
                tid = ch.tournamentId();
            }
        }
        String by = "challenge";
        String deny = TournamentRepository.setStatus(tid, TournamentRules.Status.LOCKED, by, now);
        if (deny != null) return deny;
        return TournamentRepository.setStatus(tid, TournamentRules.Status.RUNNING, by, now);
    }

    /**
     * Турнир вызова доигран (из {@code TournamentRepository.finish}): Elo и опыт, вызов DONE. Возвращает true — это был
     * вызов (очков сезона и титулов не давать).
     */
    static boolean finished(Connection c, long tid, long winnerTeamClan, long loserTeamClan, long now)
            throws SQLException {
        Challenge ch = byTournament(c, tid);
        if (ch == null) return false;
        int gain = 0;
        if (ch.state() == State.ACCEPTED && winnerTeamClan > 0 && loserTeamClan > 0) {
            gain = ClanProgress.challengeResult(c, winnerTeamClan, loserTeamClan, now);
        }
        ClanRepository.update(
                c,
                "UPDATE clan_challenges SET status = 'DONE', decided_at = ?, rated = ? WHERE id = ?",
                now,
                gain > 0 ? 1 : 0,
                ch.id());
        return true;
    }

    /** Турнир вызова отменён админом — вызов снимается. */
    static void cancelled(Connection c, long tid, long now) throws SQLException {
        ClanRepository.update(
                c,
                "UPDATE clan_challenges SET status = 'CANCELLED', decided_at = ? WHERE tournament_id = ? "
                        + "AND status = 'ACCEPTED'",
                now,
                tid);
    }

    /** Вызовы клана для экрана: входящие, исходящие, активный (принятый). */
    static List<Map<String, Object>> forClan(Connection c, long clanId, long now) throws SQLException {
        expire(c, now);
        List<Map<String, Object>> out = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT * FROM clan_challenges WHERE (from_clan = ? OR to_clan = ?) AND (status IN ('PENDING','ACCEPTED') "
                        + "OR decided_at > ?) ORDER BY id DESC LIMIT 10")) {
            ps.setLong(1, clanId);
            ps.setLong(2, clanId);
            ps.setLong(3, now - 3 * ClanRules.DAY_MS);
            try (ResultSet rs = ps.executeQuery()) {
                List<Challenge> list = new ArrayList<>();
                while (rs.next()) list.add(row(rs));
                for (Challenge ch : list) {
                    Map<String, Object> x = new LinkedHashMap<>();
                    boolean incoming = ch.toClan() == clanId;
                    x.put("id", ch.id());
                    x.put("incoming", incoming);
                    x.put("other", ClanProgress.tag(c, incoming ? ch.fromClan() : ch.toClan()));
                    x.put("otherElo", ClanProgress.elo(c, incoming ? ch.fromClan() : ch.toClan()));
                    x.put("teamSize", ch.teamSize());
                    x.put("state", ch.state().name());
                    x.put("tournamentId", ch.tournamentId());
                    x.put("expiresAt", ch.createdAt() + cfg().challengeTtlMs());
                    out.add(x);
                }
            }
        }
        return out;
    }
}
