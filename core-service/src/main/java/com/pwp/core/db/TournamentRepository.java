package com.pwp.core.db;

import com.pwp.api.cosmetics.CosmeticRules;
import com.pwp.api.social.Bracket;
import com.pwp.api.social.ClanRules;
import com.pwp.api.social.TournamentRules;
import com.pwp.api.social.TournamentRules.Kind;
import com.pwp.api.social.TournamentRules.Status;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Турниры в БД core ({@code docs/SOCIAL_PLAN.md} §3). Правила — {@link TournamentRules}, сетка — {@link Bracket}
 * (хранятся только посев и итоги матчей). Изменения — {@code synchronized}. Действия возвращают код отказа
 * ({@code pwp_core.tournament.deny.<код>}) или null.
 */
public final class TournamentRepository {
    private static final Logger LOG = LoggerFactory.getLogger(TournamentRepository.class);
    private static final SecureRandom RANDOM = new SecureRandom();

    private TournamentRepository() {}

    public record Tournament(
            long id,
            String title,
            String description,
            Bracket.Format format,
            Kind kind,
            int teamSize,
            int maxTeams,
            String map,
            String mode,
            long startsAt,
            Status status,
            List<Long> seeds,
            long createdAt) {}

    public record Team(long id, long tournamentId, String name, long clanId, String captain, String code) {}

    public record Member(String uuid, String name) {}

    // ───────────────────────────── чтение ─────────────────────────────

    private static Tournament tournament(ResultSet rs) throws SQLException {
        List<Long> seeds = new ArrayList<>();
        for (String s : rs.getString("seeds").split(",")) {
            if (!s.isBlank()) seeds.add(Long.parseLong(s.trim()));
        }
        return new Tournament(
                rs.getLong("id"),
                rs.getString("title"),
                rs.getString("description"),
                Bracket.Format.of(rs.getString("format")),
                Kind.of(rs.getString("kind")),
                rs.getInt("team_size"),
                rs.getInt("max_teams"),
                rs.getString("map_name"),
                rs.getString("mode"),
                rs.getLong("starts_at"),
                Status.of(rs.getString("status")),
                seeds,
                rs.getLong("created_at"));
    }

    static Tournament get(Connection c, long id) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT * FROM tournaments WHERE id = ?")) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? tournament(rs) : null;
            }
        }
    }

    static List<Team> teams(Connection c, long tid) throws SQLException {
        List<Team> out = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement("SELECT * FROM tournament_teams WHERE tournament_id = ? ORDER BY id")) {
            ps.setLong(1, tid);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(new Team(
                            rs.getLong("id"), tid, rs.getString("name"), rs.getLong("clan_id"),
                            rs.getString("captain_uuid"), rs.getString("code")));
                }
            }
        }
        return out;
    }

    static List<Member> roster(Connection c, long teamId) throws SQLException {
        List<Member> out = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT r.uuid, COALESCE(p.nickname, '?') FROM tournament_roster r LEFT JOIN players p ON p.uuid = r.uuid "
                        + "WHERE r.team_id = ? ORDER BY r.joined_at")) {
            ps.setLong(1, teamId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) out.add(new Member(rs.getString(1), rs.getString(2)));
            }
        }
        return out;
    }

    /** Команда игрока в турнире или null. */
    static Team teamOf(Connection c, long tid, String uuid) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT t.* FROM tournament_roster r JOIN tournament_teams t ON t.id = r.team_id "
                        + "WHERE r.tournament_id = ? AND r.uuid = ?")) {
            ps.setLong(1, tid);
            ps.setString(2, uuid);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return null;
                return new Team(
                        rs.getLong("id"), tid, rs.getString("name"), rs.getLong("clan_id"), rs.getString("captain_uuid"),
                        rs.getString("code"));
            }
        }
    }

    /** Итоги: индекс матча → [state, winner]. */
    static Map<Integer, Object[]> results(Connection c, long tid) throws SQLException {
        Map<Integer, Object[]> out = new HashMap<>();
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT match_idx, state, winner, server FROM tournament_results WHERE tournament_id = ?")) {
            ps.setLong(1, tid);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) out.put(rs.getInt(1), new Object[] {rs.getString(2), rs.getLong(3), rs.getString(4)});
            }
        }
        return out;
    }

    static List<Bracket.Match> bracket(Connection c, Tournament t) throws SQLException {
        if (t.seeds().isEmpty()) return List.of();
        Map<Integer, Long> wins = new HashMap<>();
        for (Map.Entry<Integer, Object[]> e : results(c, t.id()).entrySet()) {
            if ("done".equals(e.getValue()[0])) wins.put(e.getKey(), (Long) e.getValue()[1]);
        }
        return Bracket.resolve(Bracket.build(t.format(), t.seeds().size()), t.seeds(), wins);
    }

    // ───────────────────────────── админ ─────────────────────────────

    public record Draft(
            String title, String description, String format, String kind, int teamSize, int maxTeams, String map,
            String mode, long startsAt) {}

    /** Создать (DRAFT) или поправить черновик/регистрацию. {@code id = 0} — новый. Итог — отказ или id. */
    public static synchronized Object[] save(long id, Draft d, String by, long now) throws SQLException {
        String title = d.title() == null ? "" : d.title().replaceAll("\\p{Cntrl}", " ").trim();
        if (title.isEmpty() || title.length() > TournamentRules.TITLE_MAX) return new Object[] {"bad_title", 0L};
        int size = Math.max(TournamentRules.MIN_TEAM_SIZE, Math.min(TournamentRules.MAX_TEAM_SIZE, d.teamSize()));
        int max = Math.max(TournamentRules.MIN_TEAMS, Math.min(Bracket.MAX_TEAMS, d.maxTeams()));
        String desc = d.description() == null ? "" : d.description().replaceAll("\\p{Cntrl}", " ").trim();
        if (desc.length() > 300) desc = desc.substring(0, 300);
        String fmt = Bracket.Format.of(d.format()) == Bracket.Format.DOUBLE ? "double" : "single";
        String kind = Kind.of(d.kind()) == Kind.CLAN ? "clan" : "open";
        String map = clip(d.map(), 48);
        String mode = clip(d.mode() == null || d.mode().isBlank() ? "micro" : d.mode(), 16);
        try (Connection c = DatabaseManager.getConnection()) {
            if (id > 0) {
                Tournament t = get(c, id);
                if (t == null) return new Object[] {"no_tournament", 0L};
                if (t.status() != Status.DRAFT && t.status() != Status.REGISTRATION) return new Object[] {"bad_status", 0L};
                update(c, "UPDATE tournaments SET title = ?, description = ?, format = ?, kind = ?, team_size = ?, "
                                + "max_teams = ?, map_name = ?, mode = ?, starts_at = ?, updated_at = ? WHERE id = ?",
                        title, desc, fmt, kind, size, max, map, mode, d.startsAt(), now, id);
                return new Object[] {null, id};
            }
            try (PreparedStatement ps = c.prepareStatement(
                    "INSERT INTO tournaments (title, description, format, kind, team_size, max_teams, map_name, mode, "
                            + "starts_at, created_by, created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    Statement.RETURN_GENERATED_KEYS)) {
                bind(ps, new Object[] {title, desc, fmt, kind, size, max, map, mode, d.startsAt(), clip(by, 32), now, now});
                ps.executeUpdate();
                try (ResultSet rs = ps.getGeneratedKeys()) {
                    rs.next();
                    long nid = rs.getLong(1);
                    event(c, nid, "created", title, now);
                    return new Object[] {null, nid};
                }
            }
        }
    }

    /**
     * Смена статуса админом. LOCKED — посев из готовых команд (клановые — по очкам сезона клана, сборные следом,
     * внутри — случайно), неготовые снимаются; назад в REGISTRATION — посев сбрасывается.
     */
    public static synchronized String setStatus(long id, Status to, String by, long now) throws SQLException {
        try (Connection c = DatabaseManager.getConnection()) {
            Tournament t = get(c, id);
            if (t == null) return "no_tournament";
            List<Team> teams = teams(c, id);
            List<Team> ready = new ArrayList<>();
            for (Team tm : teams) if (TournamentRules.ready(roster(c, tm.id()).size(), t.teamSize())) ready.add(tm);
            String deny = TournamentRules.transitionDeny(t.status(), to, ready.size());
            if (deny != null) return deny;
            String seeds = null;
            if (to == Status.LOCKED) {
                Map<Long, Integer> pts = new HashMap<>();
                for (Team tm : ready) pts.put(tm.id(), tm.clanId() > 0 ? ClanRepository.seasonPoints(c, tm.clanId(), now) : -1);
                Collections.shuffle(ready, RANDOM);
                ready.sort((a, b) -> Integer.compare(pts.get(b.id()), pts.get(a.id())));
                if (ready.size() > t.maxTeams()) ready = new ArrayList<>(ready.subList(0, t.maxTeams()));
                StringBuilder sb = new StringBuilder();
                for (Team tm : ready) {
                    if (sb.length() > 0) sb.append(',');
                    sb.append(tm.id());
                }
                seeds = sb.toString();
                event(c, id, "locked", ready.size() + "", now);
            } else if (to == Status.REGISTRATION) {
                seeds = "";
                update(c, "DELETE FROM tournament_results WHERE tournament_id = ?", id);
                event(c, id, "registration", "", now);
            } else {
                event(c, id, to.name().toLowerCase(java.util.Locale.ROOT), clip(by, 32), now);
            }
            if (seeds != null) update(c, "UPDATE tournaments SET seeds = ? WHERE id = ?", seeds, id);
            if (to == Status.CANCELLED) ClanChallenges.cancelled(c, id, now);
            update(c, "UPDATE tournaments SET status = ?, updated_at = ? WHERE id = ?", to.name(), now, id);
            return null;
        }
    }

    // ───────────────────────────── команды ─────────────────────────────

    /** Заявить команду: клан — глава/офицер (имя — тег клана), сборная — капитан с названием (выдаётся код). */
    public static synchronized String register(String uuid, long tid, String rawName, long now) throws SQLException {
        try (Connection c = DatabaseManager.getConnection()) {
            Tournament t = get(c, tid);
            if (t == null) return "no_tournament";
            if (!PlayerRepository.isVerified(c, uuid)) return com.pwp.api.security.AccountTrust.NOT_VERIFIED; // состав — только проверенные
            long clanId = ClanRepository.clanOf(c, uuid);
            ClanRules.Role role = clanId == 0 ? null : ClanRepository.roleOf(c, uuid, clanId);
            boolean clanTaken = clanId > 0
                    && count(c, "SELECT COUNT(*) FROM tournament_teams WHERE tournament_id = ? AND clan_id = ?", tid, clanId) > 0;
            String deny = TournamentRules.registerDeny(
                    t.status(), t.kind(), teams(c, tid).size(), t.maxTeams(), teamOf(c, tid, uuid) != null, role, clanTaken);
            if (deny != null) return deny;
            if (t.kind() == Kind.CLAN && ClanRepository.frozen(c, clanId)) return "clan_frozen";
            if (t.kind() == Kind.CLAN && ClanRepository.recruit(c, uuid, now)) return "recruit";
            String name;
            String code = "";
            long teamClan = 0;
            if (t.kind() == Kind.CLAN) {
                ClanRepository.Clan clan = ClanRepository.clanById(c, clanId);
                name = clan.tag();
                teamClan = clanId;
            } else {
                name = TournamentRules.normalizeTeamName(rawName);
                if (name == null) return "bad_name";
                code = code();
            }
            if (count(c, "SELECT COUNT(*) FROM tournament_teams WHERE tournament_id = ? AND name = ?", tid, name) > 0)
                return "name_taken";
            long teamId;
            try (PreparedStatement ps = c.prepareStatement(
                    "INSERT INTO tournament_teams (tournament_id, name, clan_id, captain_uuid, code, created_at) "
                            + "VALUES (?, ?, ?, ?, ?, ?)",
                    Statement.RETURN_GENERATED_KEYS)) {
                bind(ps, new Object[] {tid, name, teamClan, uuid, code, now});
                ps.executeUpdate();
                try (ResultSet rs = ps.getGeneratedKeys()) {
                    rs.next();
                    teamId = rs.getLong(1);
                }
            }
            update(c, "INSERT INTO tournament_roster (tournament_id, team_id, uuid, joined_at) VALUES (?, ?, ?, ?)", tid, teamId, uuid, now);
            event(c, tid, "team", name, now);
            return null;
        }
    }

    /** Войти в команду: клановый турнир — в команду своего клана; сборные — по коду. */
    public static synchronized String join(String uuid, long tid, String code, long now) throws SQLException {
        try (Connection c = DatabaseManager.getConnection()) {
            Tournament t = get(c, tid);
            if (t == null) return "no_tournament";
            if (!PlayerRepository.isVerified(c, uuid)) return com.pwp.api.security.AccountTrust.NOT_VERIFIED; // состав — только проверенные
            Team target = null;
            if (t.kind() == Kind.CLAN) {
                long clanId = ClanRepository.clanOf(c, uuid);
                for (Team tm : teams(c, tid)) if (clanId > 0 && tm.clanId() == clanId) target = tm;
                if (target == null && clanId > 0 && t.status().open()) return "clan_not_registered";
            } else {
                String norm = TournamentRules.normalizeCode(code);
                for (Team tm : teams(c, tid)) if (norm != null && tm.code().equals(norm)) target = tm;
            }
            int size = target == null ? 0 : roster(c, target.id()).size();
            String deny = TournamentRules.joinDeny(t.status(), teamOf(c, tid, uuid) != null, size, t.teamSize(), target != null);
            if (deny != null) return t.kind() == Kind.CLAN && "bad_code".equals(deny) ? "no_clan" : deny;
            if (t.kind() == Kind.CLAN) {
                // новобранец (первые сутки в клане) и замороженный клан в состав не встают (docs/CLAN_ROLES_PLAN.md §1)
                if (ClanRepository.frozen(c, target.clanId())) return "clan_frozen";
                if (ClanRepository.recruit(c, uuid, now)) return "recruit";
            }
            update(c, "INSERT INTO tournament_roster (tournament_id, team_id, uuid, joined_at) VALUES (?, ?, ?, ?)", tid, target.id(), uuid, now);
            return null;
        }
    }

    /** Выйти из команды (до закрытия регистрации). Капитан передаёт капитанство; последний — команда снимается. */
    public static synchronized String leave(String uuid, long tid) throws SQLException {
        try (Connection c = DatabaseManager.getConnection()) {
            Tournament t = get(c, tid);
            if (t == null) return "no_tournament";
            Team team = teamOf(c, tid, uuid);
            if (team == null) return "not_in_team";
            String deny = TournamentRules.leaveDeny(t.status());
            if (deny != null) return deny;
            update(c, "DELETE FROM tournament_roster WHERE tournament_id = ? AND uuid = ?", tid, uuid);
            List<Member> rest = roster(c, team.id());
            if (rest.isEmpty()) {
                update(c, "DELETE FROM tournament_teams WHERE id = ?", team.id());
            } else if (team.captain().equalsIgnoreCase(uuid)) {
                update(c, "UPDATE tournament_teams SET captain_uuid = ? WHERE id = ?", rest.get(0).uuid(), team.id());
            }
            return null;
        }
    }

    private static String code() {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < TournamentRules.CODE_LEN; i++)
            b.append(TournamentRules.CODE_ALPHABET.charAt(RANDOM.nextInt(TournamentRules.CODE_ALPHABET.length())));
        return b.toString();
    }

    // ───────────────────────────── матчи ─────────────────────────────

    /** Матчи, готовые к запуску (обе команды известны, не запущены): для лобби. */
    public static List<Map<String, Object>> pending() throws SQLException {
        List<Map<String, Object>> out = new ArrayList<>();
        try (Connection c = DatabaseManager.getConnection()) {
            List<Tournament> running = new ArrayList<>();
            try (PreparedStatement ps = c.prepareStatement("SELECT * FROM tournaments WHERE status = 'RUNNING'");
                    ResultSet rs = ps.executeQuery()) {
                while (rs.next()) running.add(tournament(rs));
            }
            for (Tournament t : running) {
                Map<Integer, Object[]> res = results(c, t.id());
                for (Bracket.Match m : bracket(c, t)) {
                    if (!m.playable() || res.containsKey(m.spec().index())) continue;
                    out.add(matchJson(c, t, m, true));
                }
            }
        }
        return out;
    }

    private static Map<String, Object> matchJson(Connection c, Tournament t, Bracket.Match m, boolean uuids)
            throws SQLException {
        Map<String, Object> x = new LinkedHashMap<>();
        x.put("tournamentId", t.id());
        x.put("title", t.title());
        x.put("match", m.spec().index());
        x.put("map", t.map());
        x.put("mode", t.mode());
        x.put("teamSize", t.teamSize());
        x.put("minToStart", TournamentRules.minToStart(t.teamSize()));
        x.put("a", teamJson(c, m.a(), uuids));
        x.put("b", teamJson(c, m.b(), uuids));
        return x;
    }

    private static Map<String, Object> teamJson(Connection c, Long teamId, boolean uuids) throws SQLException {
        Map<String, Object> x = new LinkedHashMap<>();
        x.put("id", teamId == null ? -1 : teamId);
        if (teamId == null || teamId <= 0) return x;
        try (PreparedStatement ps = c.prepareStatement("SELECT name FROM tournament_teams WHERE id = ?")) {
            ps.setLong(1, teamId);
            try (ResultSet rs = ps.executeQuery()) {
                x.put("name", rs.next() ? rs.getString(1) : "?");
            }
        }
        List<Object> players = new ArrayList<>();
        for (Member m : roster(c, teamId)) {
            if (uuids) players.add(Map.of("uuid", m.uuid(), "name", m.name()));
            else players.add(m.name());
        }
        x.put("players", players);
        return x;
    }

    /** Лобби берёт матч: READY → live (второй раз — отказ). Итог — данные матча с составами или null. */
    public static synchronized Map<String, Object> claim(long tid, int idx, String server, long now) throws SQLException {
        try (Connection c = DatabaseManager.getConnection()) {
            Tournament t = get(c, tid);
            if (t == null || t.status() != Status.RUNNING) return null;
            if (results(c, tid).containsKey(idx)) return null;
            for (Bracket.Match m : bracket(c, t)) {
                if (m.spec().index() != idx || !m.playable()) continue;
                update(c, "INSERT INTO tournament_results (tournament_id, match_idx, state, server, updated_at) VALUES (?, ?, 'live', ?, ?)",
                        tid, idx, clip(server, 64), now);
                Map<String, Object> x = matchJson(c, t, m, true);
                event(c, tid, "live", teamName(c, m.a()) + " — " + teamName(c, m.b()), now);
                return x;
            }
            return null;
        }
    }

    /**
     * Итог матча (сервер матча или судья). Победитель — одна из команд пары. Сетка доиграна — турнир FINISHED, места,
     * очки кланам и титулы. Итог — отказ или null.
     */
    public static synchronized String result(long tid, int idx, long winner, String by, long now) throws SQLException {
        try (Connection c = DatabaseManager.getConnection()) {
            Tournament t = get(c, tid);
            if (t == null) return "no_tournament";
            if (t.status() != Status.RUNNING) return "bad_status";
            Bracket.Match match = null;
            for (Bracket.Match m : bracket(c, t)) if (m.spec().index() == idx) match = m;
            if (match == null || !match.playable()) return "bad_match";
            if (winner != match.a() && winner != match.b()) return "bad_winner";
            update(c, "REPLACE INTO tournament_results (tournament_id, match_idx, state, winner, server, by_name, updated_at) "
                            + "VALUES (?, ?, 'done', ?, '', ?, ?)",
                    tid, idx, winner, clip(by, 32), now);
            long loser = winner == match.a() ? match.b() : match.a();
            event(c, tid, "result", teamName(c, winner) + " > " + teamName(c, loser), now);
            List<Bracket.Match> after = bracket(c, t);
            Long champ = Bracket.champion(after);
            if (champ != null) finish(c, t, after, now);
            return null;
        }
    }

    /** Лобби: матч не состоялся (сервер упал, не набрались) — снять отметку «идёт», итог не трогать. */
    public static synchronized boolean release(long tid, int idx, long now) throws SQLException {
        try (Connection c = DatabaseManager.getConnection()) {
            int n = update(c, "DELETE FROM tournament_results WHERE tournament_id = ? AND match_idx = ? AND state = 'live'", tid, idx);
            if (n > 0) event(c, tid, "released", "#" + (idx + 1), now);
            return n > 0;
        }
    }

    /** Судья: отменить итог или запуск матча (переиграть). */
    public static synchronized String reset(long tid, int idx, long now) throws SQLException {
        try (Connection c = DatabaseManager.getConnection()) {
            Tournament t = get(c, tid);
            if (t == null) return "no_tournament";
            if (t.status() != Status.RUNNING) return "bad_status";
            // нельзя отменить матч, от которого уже сыграны следующие: сначала их
            for (Bracket.Match m : bracket(c, t)) {
                boolean fed = (m.spec().a().kind() != 'S' && m.spec().a().index() == idx)
                        || (m.spec().b().kind() != 'S' && m.spec().b().index() == idx);
                if (fed && results(c, tid).containsKey(m.spec().index())) return "next_played";
            }
            update(c, "DELETE FROM tournament_results WHERE tournament_id = ? AND match_idx = ?", tid, idx);
            event(c, tid, "reset", "#" + (idx + 1), now);
            return null;
        }
    }

    private static void finish(Connection c, Tournament t, List<Bracket.Match> resolved, long now) throws SQLException {
        update(c, "UPDATE tournaments SET status = 'FINISHED', updated_at = ? WHERE id = ?", now, t.id());
        Map<Long, Integer> places = Bracket.places(resolved);
        Long champ = Bracket.champion(resolved);
        event(c, t.id(), "finished", teamName(c, champ), now);
        // вызов клан на клан: только рейтинг и опыт, без очков сезона и титулов
        long winClan = 0, loseClan = 0;
        for (Team tm : teams(c, t.id())) {
            if (!t.seeds().contains(tm.id())) continue;
            if (champ != null && tm.id() == champ) winClan = tm.clanId();
            else loseClan = tm.clanId();
        }
        if (ClanChallenges.finished(c, t.id(), winClan, loseClan, now)) return;
        for (Team tm : teams(c, t.id())) {
            if (!t.seeds().contains(tm.id())) continue;
            int place = places.getOrDefault(tm.id(), 0);
            if (tm.clanId() > 0) {
                try {
                    ClanRepository.addTournamentPoints(tm.clanId(), t.id(), place, now);
                } catch (SQLException e) {
                    LOG.warn("Очки клану {} за турнир {} не начислены: {}", tm.clanId(), t.id(), e.getMessage());
                }
            }
            String title = place == 1 ? "title_tournament_champion" : place == 2 ? "title_tournament_finalist" : null;
            if (title == null) continue;
            for (Member m : roster(c, tm.id())) {
                try {
                    String err = com.pwp.core.progress.CosmeticAwards.grant(m.uuid(), title, CosmeticRules.SOURCE_EVENT, null);
                    if (err != null) LOG.warn("Титул {} игроку {} не выдан: {}", title, m.uuid(), err);
                } catch (Exception e) {
                    LOG.warn("Титул {} игроку {} не выдан: {}", title, m.uuid(), e.getMessage());
                }
            }
        }
    }

    // ───────────────────────────── сводки ─────────────────────────────

    /** Список турниров (сайт, игра): черновики — только админу. */
    public static List<Map<String, Object>> list(boolean drafts) throws SQLException {
        List<Map<String, Object>> out = new ArrayList<>();
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement(
                        "SELECT * FROM tournaments " + (drafts ? "" : "WHERE status <> 'DRAFT' ")
                                + "ORDER BY FIELD(status, 'RUNNING', 'LOCKED', 'REGISTRATION', 'DRAFT', 'FINISHED', 'CANCELLED'), "
                                + "starts_at DESC, id DESC LIMIT 50");
                ResultSet rs = ps.executeQuery()) {
            List<Tournament> ts = new ArrayList<>();
            while (rs.next()) ts.add(tournament(rs));
            for (Tournament t : ts) out.add(summary(c, t));
        }
        return out;
    }

    private static Map<String, Object> summary(Connection c, Tournament t) throws SQLException {
        Map<String, Object> x = new LinkedHashMap<>();
        x.put("id", t.id());
        x.put("title", t.title());
        x.put("description", t.description());
        x.put("status", t.status().name());
        x.put("format", t.format().name().toLowerCase(java.util.Locale.ROOT));
        x.put("kind", t.kind().name().toLowerCase(java.util.Locale.ROOT));
        x.put("teamSize", t.teamSize());
        x.put("maxTeams", t.maxTeams());
        x.put("map", t.map());
        x.put("mode", t.mode());
        x.put("startsAt", t.startsAt());
        x.put("teams", teams(c, t.id()).size());
        if (t.status() == Status.FINISHED) {
            Long champ = Bracket.champion(bracket(c, t));
            if (champ != null) x.put("champion", teamName(c, champ));
        }
        return x;
    }

    /** Страница турнира: команды (ники), сетка, события. {@code uuids} — с uuid игроков (сервер), иначе только ники. */
    public static Map<String, Object> view(long tid, boolean uuids) throws SQLException {
        try (Connection c = DatabaseManager.getConnection()) {
            Tournament t = get(c, tid);
            if (t == null || (!uuids && t.status() == Status.DRAFT)) return null;
            Map<String, Object> x = summary(c, t);
            List<Map<String, Object>> teams = new ArrayList<>();
            for (Team tm : teams(c, tid)) {
                Map<String, Object> tj = new LinkedHashMap<>();
                tj.put("id", tm.id());
                tj.put("name", tm.name());
                tj.put("clan", tm.clanId() > 0);
                List<Member> r = roster(c, tm.id());
                tj.put("ready", TournamentRules.ready(r.size(), t.teamSize()));
                tj.put("seed", t.seeds().indexOf(tm.id()) + 1);
                List<Object> pl = new ArrayList<>();
                for (Member m : r) pl.add(uuids ? Map.of("uuid", m.uuid(), "name", m.name()) : m.name());
                tj.put("players", pl);
                for (Member m : r) if (m.uuid().equalsIgnoreCase(tm.captain())) tj.put("captain", m.name());
                teams.add(tj);
            }
            x.put("teamList", teams);
            Map<Integer, Object[]> res = results(c, tid);
            List<Map<String, Object>> matches = new ArrayList<>();
            List<Bracket.Match> br = bracket(c, t);
            for (Bracket.Match m : br) {
                Map<String, Object> mj = new LinkedHashMap<>();
                mj.put("idx", m.spec().index());
                mj.put("side", m.spec().side().name());
                mj.put("round", m.spec().round());
                mj.put("slot", m.spec().slot());
                mj.put("a", m.a() == null ? -1 : m.a());
                mj.put("b", m.b() == null ? -1 : m.b());
                mj.put("winner", m.winner() == null ? -1 : m.winner());
                Object[] r = res.get(m.spec().index());
                String st = m.status().name();
                if (m.status() == Bracket.Status.READY && r != null && "live".equals(r[0])) st = "LIVE";
                mj.put("status", st);
                mj.put("bye", m.status() == Bracket.Status.DONE && !m.real());
                matches.add(mj);
            }
            x.put("matches", matches);
            if (!br.isEmpty()) {
                List<Map<String, Object>> pl = new ArrayList<>();
                for (Map.Entry<Long, Integer> e : Bracket.places(br).entrySet())
                    pl.add(Map.of("team", teamName(c, e.getKey()), "place", e.getValue()));
                x.put("places", pl);
            }
            x.put("events", events(c, tid, 0, 30));
            return x;
        }
    }

    /** Для экрана игрока: турниры (не черновики, не старые) и его команда в каждом (код — капитану). */
    public static Map<String, Object> me(String uuid, long now) throws SQLException {
        Map<String, Object> out = new LinkedHashMap<>();
        List<Map<String, Object>> list = new ArrayList<>();
        try (Connection c = DatabaseManager.getConnection()) {
            List<Tournament> ts = new ArrayList<>();
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT * FROM tournaments WHERE status IN ('REGISTRATION', 'LOCKED', 'RUNNING') "
                            + "OR (status = 'FINISHED' AND updated_at > ?) ORDER BY starts_at, id LIMIT 20")) {
                ps.setLong(1, now - 7 * ClanRules.DAY_MS);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) ts.add(tournament(rs));
                }
            }
            long clanId = ClanRepository.clanOf(c, uuid);
            ClanRules.Role role = clanId == 0 ? null : ClanRepository.roleOf(c, uuid, clanId);
            boolean verified = PlayerRepository.isVerified(c, uuid);
            for (Tournament t : ts) {
                Map<String, Object> x = summary(c, t);
                Team team = teamOf(c, t.id(), uuid);
                if (team != null) {
                    Map<String, Object> tj = new LinkedHashMap<>();
                    tj.put("id", team.id());
                    tj.put("name", team.name());
                    boolean captain = team.captain().equalsIgnoreCase(uuid);
                    tj.put("captain", captain);
                    if (captain && !team.code().isEmpty()) tj.put("code", team.code());
                    List<Object> names = new ArrayList<>();
                    for (Member m : roster(c, team.id())) names.add(m.name());
                    tj.put("players", names);
                    tj.put("ready", TournamentRules.ready(names.size(), t.teamSize()));
                    x.put("myTeam", tj);
                    // ближайший матч моей команды
                    Map<Integer, Object[]> res = results(c, t.id());
                    for (Bracket.Match m : bracket(c, t)) {
                        if (!m.playable()) continue;
                        if (m.a() != team.id() && m.b() != team.id()) continue;
                        Object[] r = res.get(m.spec().index());
                        x.put("myMatch", Map.of(
                                "idx", m.spec().index(),
                                "vs", teamName(c, m.a() == team.id() ? m.b() : m.a()),
                                "live", r != null && "live".equals(r[0])));
                        break;
                    }
                } else {
                    boolean clanTaken = clanId > 0
                            && count(c, "SELECT COUNT(*) FROM tournament_teams WHERE tournament_id = ? AND clan_id = ?", t.id(), clanId) > 0;
                    String deny = TournamentRules.registerDeny(
                            t.status(), t.kind(), teams(c, t.id()).size(), t.maxTeams(), false, role, clanTaken);
                    if (deny == null && !verified) deny = com.pwp.api.security.AccountTrust.NOT_VERIFIED;
                    x.put("registerDeny", deny == null ? "" : deny);
                    x.put("clanTeam", clanTaken);
                }
                list.add(x);
            }
        }
        out.put("tournaments", list);
        return out;
    }

    /** События после id (боты, сайт). Без uuid. */
    public static List<Map<String, Object>> events(long after, int limit) throws SQLException {
        try (Connection c = DatabaseManager.getConnection()) {
            return events(c, 0, after, limit);
        }
    }

    private static List<Map<String, Object>> events(Connection c, long tid, long after, int limit) throws SQLException {
        List<Map<String, Object>> out = new ArrayList<>();
        String sql = "SELECT e.*, t.title FROM tournament_events e JOIN tournaments t ON t.id = e.tournament_id WHERE t.status <> 'DRAFT' AND "
                + (tid > 0 ? "e.tournament_id = ? ORDER BY e.id DESC" : "e.id > ? ORDER BY e.id") + " LIMIT ?";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setLong(1, tid > 0 ? tid : after);
            ps.setInt(2, Math.max(1, Math.min(limit, 200)));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> x = new LinkedHashMap<>();
                    x.put("id", rs.getLong("id"));
                    x.put("tournamentId", rs.getLong("tournament_id"));
                    x.put("title", rs.getString("title"));
                    x.put("kind", rs.getString("kind"));
                    x.put("text", rs.getString("text"));
                    x.put("at", rs.getLong("created_at"));
                    out.add(x);
                }
            }
        }
        return out;
    }

    /** Турниры клана для страницы клана: название и место (0 — участник). */
    public static List<Map<String, Object>> clanHistory(long clanId) throws SQLException {
        List<Map<String, Object>> out = new ArrayList<>();
        if (clanId <= 0) return out;
        try (Connection c = DatabaseManager.getConnection()) {
            List<Object[]> rows = new ArrayList<>();
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT tt.id, tt.tournament_id FROM tournament_teams tt JOIN tournaments t ON t.id = tt.tournament_id "
                            + "WHERE tt.clan_id = ? AND t.status IN ('RUNNING', 'FINISHED') ORDER BY t.id DESC LIMIT 20")) {
                ps.setLong(1, clanId);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) rows.add(new Object[] {rs.getLong(1), rs.getLong(2)});
                }
            }
            for (Object[] r : rows) {
                Tournament t = get(c, (Long) r[1]);
                Map<String, Object> x = new LinkedHashMap<>();
                x.put("id", t.id());
                x.put("title", t.title());
                x.put("status", t.status().name());
                x.put("place", Bracket.places(bracket(c, t)).getOrDefault((Long) r[0], 0));
                out.add(x);
            }
        }
        return out;
    }

    // ───────────────────────────── служебное ─────────────────────────────

    static String teamName(Connection c, Long teamId) throws SQLException {
        if (teamId == null || teamId <= 0) return "—";
        try (PreparedStatement ps = c.prepareStatement("SELECT name FROM tournament_teams WHERE id = ?")) {
            ps.setLong(1, teamId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getString(1) : "?";
            }
        }
    }

    private static void event(Connection c, long tid, String kind, String text, long now) throws SQLException {
        update(c, "INSERT INTO tournament_events (tournament_id, kind, text, created_at) VALUES (?, ?, ?, ?)",
                tid, kind, clip(text, 200), now);
    }

    private static String clip(String s, int max) {
        String t = s == null ? "" : s.replaceAll("\\p{Cntrl}", " ").trim();
        return t.length() > max ? t.substring(0, max) : t;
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
