package com.pwp.core.db;

import com.pwp.api.progress.WeeklyQuests;
import com.pwp.api.social.ClanLevels;
import com.pwp.api.social.ClanQuests;
import com.pwp.api.social.SocialConfig;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Прогресс кланов ({@code docs/SOCIAL_PLAN.md} §6.3): опыт и уровень ({@link ClanLevels}), задания недели
 * ({@link ClanQuests}), рейтинг вызовов (Elo). Начисляет core при записи матча — не мод и не клиент. Новый уровень и
 * выполненное задание — запись в журнал клана (лента в игре и в Discord).
 */
public final class ClanProgress {
    private ClanProgress() {}

    /** Строка сыгравшего человека матча (засчитанного режима). */
    public record Line(
            String uuid, String team, int squadId, int score, int kills, int revives, int captures, int vehicleKills) {}

    private static SocialConfig cfg() {
        return SocialConfigStore.get();
    }

    /**
     * Матч засчитанного режима: очки сезона ({@code ClanRepository.addMatchPoints}), опыт клану за каждого бойца
     * (×1.5, если в его отряде был ещё боец клана) и задания недели. Повторная запись того же матча очки не удваивает;
     * опыт и задания пишутся один раз на матч по метке в {@code clan_points} (ref = id матча, reason {@code xp}).
     */
    public static void applyMatch(List<Line> lines, String winner, long matchId, long now) throws SQLException {
        if (lines.isEmpty()) return;
        Map<String, String> teams = new LinkedHashMap<>();
        for (Line l : lines) teams.put(l.uuid(), l.team());
        ClanRepository.addMatchPoints(teams, winner, matchId, now);
        try (Connection c = DatabaseManager.getConnection()) {
            Map<String, Long> clanOf = new LinkedHashMap<>();
            try (PreparedStatement ps = c.prepareStatement("SELECT uuid, clan_id FROM clan_members WHERE uuid IN ("
                    + ClanRepository.marks(teams.size()) + ")")) {
                int i = 1;
                for (String u : teams.keySet()) ps.setString(i++, u);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) clanOf.put(rs.getString(1), rs.getLong(2));
                }
            }
            // клан → его бойцы в этом матче
            Map<Long, List<Line>> byClan = new LinkedHashMap<>();
            for (Line l : lines) {
                Long clan = clanOf.get(l.uuid());
                if (clan != null) byClan.computeIfAbsent(clan, k -> new ArrayList<>()).add(l);
            }
            for (Map.Entry<Long, List<Line>> e : byClan.entrySet()) {
                long clanId = e.getKey();
                // метка «матч уже учтён» — повторная запись матча не начисляет второй раз
                int fresh = ClanRepository.update(
                        c,
                        "INSERT IGNORE INTO clan_points (clan_id, points, reason, ref, created_at) VALUES (?, 0, 'xp', ?, ?)",
                        clanId,
                        String.valueOf(matchId),
                        now);
                if (fresh == 0) continue;
                List<Line> mine = e.getValue();
                Map<String, Integer> perSquad = new LinkedHashMap<>();
                Map<String, Integer> perTeam = new LinkedHashMap<>();
                for (Line l : mine) {
                    if (l.squadId() >= 0) perSquad.merge(l.team() + ":" + l.squadId(), 1, Integer::sum);
                    perTeam.merge(l.team(), 1, Integer::sum);
                }
                int xp = 0;
                boolean squadTogether = false;
                List<ClanQuests.Line> qLines = new ArrayList<>();
                for (Line l : mine) {
                    boolean mate = l.squadId() >= 0 && perSquad.getOrDefault(l.team() + ":" + l.squadId(), 0) >= 2;
                    squadTogether |= mate;
                    xp += ClanLevels.matchXp(l.score(), mate);
                    qLines.add(new ClanQuests.Line(l.kills(), l.revives(), l.captures(), l.vehicleKills()));
                }
                boolean wonTogether = winner != null
                        && !winner.isEmpty()
                        && perTeam.getOrDefault(winner.toUpperCase(java.util.Locale.ROOT), 0) >= 2;
                addXp(c, clanId, xp, now);
                if (cfg().on(SocialConfig.CLAN_QUESTS))
                    applyQuests(c, clanId, new ClanQuests.ClanMatch(wonTogether, squadTogether, qLines), now);
            }
        }
    }

    /** Добавить опыт клану; новый уровень — в журнал ({@code level_up}, detail = уровень). */
    static void addXp(Connection c, long clanId, int xp, long now) throws SQLException {
        if (xp <= 0) return;
        long before = 0;
        try (PreparedStatement ps = c.prepareStatement("SELECT xp FROM clans WHERE id = ? AND disbanded = 0")) {
            ps.setLong(1, clanId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return;
                before = rs.getLong(1);
            }
        }
        ClanRepository.update(c, "UPDATE clans SET xp = xp + ? WHERE id = ?", xp, clanId);
        int was = ClanLevels.level(before), now2 = ClanLevels.level(before + xp);
        if (now2 > was && cfg().on(SocialConfig.CLAN_LEVELS))
            ClanRepository.history(c, clanId, "level_up", "", "", String.valueOf(now2), now);
    }

    public static void addXp(long clanId, int xp, long now) throws SQLException {
        try (Connection c = DatabaseManager.getConnection()) {
            addXp(c, clanId, xp, now);
        }
    }

    static String weekKey(long now) {
        return WeeklyQuests.weekStart(now).toString();
    }

    private static Map<String, Integer> questProgress(Connection c, long clanId, String week) throws SQLException {
        Map<String, Integer> m = new LinkedHashMap<>();
        try (PreparedStatement ps =
                c.prepareStatement("SELECT kind, progress FROM clan_quest_progress WHERE clan_id = ? AND week = ?")) {
            ps.setLong(1, clanId);
            ps.setString(2, week);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) m.put(rs.getString(1), rs.getInt(2));
            }
        }
        return m;
    }

    private static List<ClanQuests.Quest> quests(Connection c, long clanId, long now) throws SQLException {
        LocalDate week = WeeklyQuests.weekStart(now);
        int members = ClanRepository.memberCount(c, clanId);
        return ClanQuests.forWeek(week, clanId, members);
    }

    private static void applyQuests(Connection c, long clanId, ClanQuests.ClanMatch m, long now) throws SQLException {
        String week = weekKey(now);
        List<ClanQuests.Quest> qs = quests(c, clanId, now);
        for (ClanQuests.Update u : ClanQuests.apply(qs, questProgress(c, clanId, week), m)) {
            if (u.after() == u.before()) continue;
            ClanRepository.update(
                    c,
                    "INSERT INTO clan_quest_progress (clan_id, week, kind, progress, done_at) VALUES (?, ?, ?, ?, ?) "
                            + "ON DUPLICATE KEY UPDATE progress = VALUES(progress), done_at = IF(done_at = 0, "
                            + "VALUES(done_at), done_at)",
                    clanId,
                    week,
                    u.quest().id(),
                    u.after(),
                    u.justDone() ? now : 0);
            if (u.justDone()) {
                ClanRepository.history(c, clanId, "quest_done", "", "", u.quest().id(), now);
                addXp(c, clanId, ClanLevels.QUEST_XP, now);
            }
        }
    }

    /** Задания клана этой недели для экрана: вид, цель, прогресс, конец недели. */
    static Map<String, Object> questsJson(Connection c, ClanRepository.Clan clan, long now) throws SQLException {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("enabled", cfg().on(SocialConfig.CLAN_QUESTS));
        out.put("endsAt", WeeklyQuests.weekEndsAt(WeeklyQuests.weekStart(now)));
        out.put("rewardXp", ClanLevels.QUEST_XP);
        List<Map<String, Object>> list = new ArrayList<>();
        Map<String, Integer> progress = questProgress(c, clan.id(), weekKey(now));
        for (ClanQuests.Quest q : quests(c, clan.id(), now)) {
            Map<String, Object> x = new LinkedHashMap<>();
            x.put("id", q.id());
            x.put("target", q.target());
            x.put("progress", Math.min(q.target(), progress.getOrDefault(q.id(), 0)));
            list.add(x);
        }
        out.put("list", list);
        return out;
    }

    /**
     * Итог вызова: Elo победителю и проигравшему ({@link ClanLevels#eloGain}, K из настроек), опыт, журнал обоим.
     * Возвращает изменение рейтинга.
     */
    static int challengeResult(Connection c, long winner, long loser, long now) throws SQLException {
        int ra = elo(c, winner), rb = elo(c, loser);
        int gain = ClanLevels.eloGain(ra, rb, cfg().get(SocialConfig.ELO_K));
        ClanRepository.update(c, "UPDATE clans SET elo = elo + ? WHERE id = ?", gain, winner);
        ClanRepository.update(c, "UPDATE clans SET elo = GREATEST(0, elo - ?) WHERE id = ?", gain, loser);
        String wt = tag(c, winner), lt = tag(c, loser);
        ClanRepository.history(c, winner, "challenge_won", "", lt, "+" + gain, now);
        ClanRepository.history(c, loser, "challenge_lost", "", wt, "-" + gain, now);
        addXp(c, winner, ClanLevels.CHALLENGE_WIN_XP, now);
        addXp(c, loser, ClanLevels.CHALLENGE_LOSS_XP, now);
        return gain;
    }

    static int elo(Connection c, long clanId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT elo FROM clans WHERE id = ?")) {
            ps.setLong(1, clanId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : ClanLevels.ELO_START;
            }
        }
    }

    static String tag(Connection c, long clanId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT tag FROM clans WHERE id = ?")) {
            ps.setLong(1, clanId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getString(1) : "?";
            }
        }
    }
}
