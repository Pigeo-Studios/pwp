package com.pwp.core.db;

import com.pwp.api.progress.WeeklyQuests;
import com.pwp.api.social.ClanLevels;
import com.pwp.api.social.ClanActivity;
import com.pwp.api.social.ClanContracts;
import com.pwp.api.social.ChallengeRules;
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
 * Прогресс кланов ({@code docs/SOCIAL_PLAN.md} §6.3, {@code docs/QUESTS_CLANS_SEASONS_PLAN.md} §4.4, §7.2): опыт и
 * уровень ({@link ClanLevels}: недельный потолок с матчей, престиж после последнего уровня), контракт недели
 * ({@link ClanContracts}), активные бойцы ({@link ClanActivity}), рейтинг вызовов (Elo). Начисляет core при записи
 * матча — не мод и не клиент. Новый уровень, выбор и ступень контракта — запись в журнал клана (лента в игре и в
 * Discord).
 */
public final class ClanProgress {
    private ClanProgress() {}

    /** Строка сыгравшего человека матча (засчитанного режима). */
    public record Line(
            String uuid,
            String team,
            int squadId,
            int score,
            int revives,
            int captures,
            int fobs,
            int defends,
            int logistics) {}

    private static SocialConfig cfg() {
        return SocialConfigStore.get();
    }

    /**
     * Матч засчитанного режима: отметка активности бойцов, очки сезона ({@code ClanRepository.addMatchPoints}), опыт
     * клану за каждого бойца (×1.5, если в его отряде был ещё боец клана; до последнего уровня — в пределах недельного
     * потолка) и контракт недели. Повторная запись того же матча ничего не удваивает: опыт и контракт пишутся один раз
     * на матч по метке в {@code clan_points} (ref = id матча, reason {@code xp}).
     */
    public static void applyMatch(List<Line> lines, String winner, long matchId, long now) throws SQLException {
        if (lines.isEmpty()) return;
        Map<String, String> teams = new LinkedHashMap<>();
        for (Line l : lines) teams.put(l.uuid(), l.team());
        ClanRepository.addMatchPoints(teams, winner, matchId, now);
        try (Connection c = DatabaseManager.getConnection()) {
            markActivity(c, teams.keySet(), matchId, now);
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
                List<ClanContracts.Line> cLines = new ArrayList<>();
                for (Line l : mine) {
                    boolean mate = l.squadId() >= 0 && perSquad.getOrDefault(l.team() + ":" + l.squadId(), 0) >= 2;
                    squadTogether |= mate;
                    xp += ClanLevels.matchXp(l.score(), mate);
                    cLines.add(new ClanContracts.Line(l.revives(), l.captures(), l.fobs(), l.defends(), l.logistics()));
                }
                boolean wonTogether = winner != null
                        && !winner.isEmpty()
                        && perTeam.getOrDefault(winner.toUpperCase(java.util.Locale.ROOT), 0) >= 2;
                addMatchXp(c, clanId, xp, now);
                if (cfg().on(SocialConfig.CLAN_QUESTS))
                    applyContract(c, clanId, new ClanContracts.ClanMatch(wonTogether, squadTogether, cLines), now);
            }
        }
    }

    // ───────────────────────────── активность ─────────────────────────────

    /** Отметить засчитанный матч людей (для {@link ClanActivity}); старые отметки — чистка. */
    private static void markActivity(Connection c, java.util.Collection<String> uuids, long matchId, long now)
            throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT IGNORE INTO clan_member_matches (uuid, match_id, created_at) VALUES (?, ?, ?)")) {
            for (String u : uuids) {
                ps.setString(1, u);
                ps.setLong(2, matchId);
                ps.setLong(3, now);
                ps.addBatch();
            }
            ps.executeBatch();
        }
        ClanRepository.update(c, "DELETE FROM clan_member_matches WHERE created_at < ?", now - ClanActivity.KEEP_MS);
    }

    /** Активных бойцов клана: не меньше {@link ClanActivity#MIN_MATCHES} засчитанных матчей за окно. */
    public static int activeCount(Connection c, long clanId, long now) throws SQLException {
        return activeByClan(c, now, clanId).getOrDefault(clanId, 0);
    }

    /** Активных бойцов по кланам (все кланы, если {@code onlyClan} ≤ 0). */
    static Map<Long, Integer> activeByClan(Connection c, long now, long onlyClan) throws SQLException {
        Map<Long, Integer> out = new LinkedHashMap<>();
        String sql = "SELECT m.clan_id, COUNT(*) FROM clan_members m WHERE "
                + (onlyClan > 0 ? "m.clan_id = ? AND " : "")
                + "(SELECT COUNT(*) FROM clan_member_matches a WHERE a.uuid = m.uuid AND a.created_at > ?) >= ? "
                + "GROUP BY m.clan_id";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            int i = 1;
            if (onlyClan > 0) ps.setLong(i++, onlyClan);
            ps.setLong(i++, now - ClanActivity.WINDOW_MS);
            ps.setInt(i, ClanActivity.MIN_MATCHES);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) out.put(rs.getLong(1), rs.getInt(2));
            }
        }
        return out;
    }

    // ───────────────────────────── опыт ─────────────────────────────

    /** Опыт с матча в пределах недельного потолка (до последнего уровня; дальше — весь, в престиж). */
    private static void addMatchXp(Connection c, long clanId, int gain, long now) throws SQLException {
        if (gain <= 0) return;
        String week = weekKey(now);
        int earned = 0;
        try (PreparedStatement ps =
                c.prepareStatement("SELECT match_xp FROM clan_week_xp WHERE clan_id = ? AND week = ?")) {
            ps.setLong(1, clanId);
            ps.setString(2, week);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) earned = rs.getInt(1);
            }
        }
        int got = ClanLevels.matchXpAllowed(clanXp(c, clanId), earned, gain, activeCount(c, clanId, now));
        if (got <= 0) return;
        ClanRepository.update(
                c,
                "INSERT INTO clan_week_xp (clan_id, week, match_xp) VALUES (?, ?, ?) "
                        + "ON DUPLICATE KEY UPDATE match_xp = match_xp + VALUES(match_xp)",
                clanId,
                week,
                got);
        addXp(c, clanId, got, now);
    }

    private static long clanXp(Connection c, long clanId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT xp FROM clans WHERE id = ?")) {
            ps.setLong(1, clanId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0;
            }
        }
    }

    /**
     * Добавить опыт клану (без потолка: контракт, вызов, турнир); новый уровень — в журнал ({@code level_up}, detail =
     * уровень); часть выше начала последнего уровня — ещё и в опыт престижа, новая звезда — в журнал
     * ({@code prestige_star}).
     */
    static void addXp(Connection c, long clanId, int xp, long now) throws SQLException {
        if (xp <= 0) return;
        long before = 0, prestigeBefore = 0;
        try (PreparedStatement ps =
                c.prepareStatement("SELECT xp, prestige_xp FROM clans WHERE id = ? AND disbanded = 0")) {
            ps.setLong(1, clanId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return;
                before = rs.getLong(1);
                prestigeBefore = rs.getLong(2);
            }
        }
        long prestige = ClanLevels.prestigeGain(before, xp);
        ClanRepository.update(
                c, "UPDATE clans SET xp = xp + ?, prestige_xp = prestige_xp + ? WHERE id = ?", xp, prestige, clanId);
        boolean levels = cfg().on(SocialConfig.CLAN_LEVELS);
        int was = ClanLevels.level(before), now2 = ClanLevels.level(before + xp);
        if (now2 > was && levels) ClanRepository.history(c, clanId, "level_up", "", "", String.valueOf(now2), now);
        int starsWas = ClanLevels.stars(prestigeBefore), stars = ClanLevels.stars(prestigeBefore + prestige);
        if (stars > starsWas && levels)
            ClanRepository.history(c, clanId, "prestige_star", "", "", String.valueOf(stars), now);
    }

    public static void addXp(long clanId, int xp, long now) throws SQLException {
        try (Connection c = DatabaseManager.getConnection()) {
            addXp(c, clanId, xp, now);
        }
    }

    static String weekKey(long now) {
        return WeeklyQuests.weekStart(now).toString();
    }

    // ───────────────────────────── контракт недели ─────────────────────────────

    /** Строка контракта недели: снимок активных, выбранный вид ('' — не выбран), кто выбрал, оплаченная ступень. */
    record Week(String week, int active, String kind, String chosenBy, ClanContracts.Tier paid) {
        ClanContracts.Kind chosen() {
            return ClanContracts.Kind.byId(kind);
        }
    }

    /**
     * Контракт недели клана; нет строки — создаётся со снимком активных бойцов (цели не меняются посреди недели).
     */
    static Week week(Connection c, long clanId, long now) throws SQLException {
        String week = weekKey(now);
        Week w = readWeek(c, clanId, week);
        if (w != null) return w;
        ClanRepository.update(
                c,
                "INSERT IGNORE INTO clan_contracts (clan_id, week, active) VALUES (?, ?, ?)",
                clanId,
                week,
                activeCount(c, clanId, now));
        w = readWeek(c, clanId, week);
        return w != null ? w : new Week(week, 0, "", "", ClanContracts.Tier.NONE);
    }

    private static Week readWeek(Connection c, long clanId, String week) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT active, kind, chosen_by, paid FROM clan_contracts WHERE clan_id = ? AND week = ?")) {
            ps.setLong(1, clanId);
            ps.setString(2, week);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return null;
                return new Week(
                        week, rs.getInt(1), rs.getString(2), rs.getString(3), ClanContracts.Tier.of(rs.getInt(4)));
            }
        }
    }

    static List<ClanContracts.Contract> options(long clanId, Week w) {
        return ClanContracts.options(LocalDate.parse(w.week()), clanId, w.active());
    }

    private static Map<String, Integer> progress(Connection c, long clanId, String week) throws SQLException {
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

    private static void applyContract(Connection c, long clanId, ClanContracts.ClanMatch m, long now)
            throws SQLException {
        Week w = week(c, clanId, now);
        List<ClanContracts.Contract> opts = options(clanId, w);
        Map<String, Integer> progress = progress(c, clanId, w.week());
        ClanContracts.Kind chosen = w.chosen();
        for (ClanContracts.Update u : ClanContracts.apply(opts, progress, m)) {
            // выбран — копится только он; не выбран — все три (ничего не теряется до выбора)
            if (u.after() == u.before() || (chosen != null && u.contract().kind() != chosen)) continue;
            ClanRepository.update(
                    c,
                    "INSERT INTO clan_quest_progress (clan_id, week, kind, progress, done_at) VALUES (?, ?, ?, ?, ?) "
                            + "ON DUPLICATE KEY UPDATE progress = VALUES(progress), done_at = IF(done_at = 0, "
                            + "VALUES(done_at), done_at)",
                    clanId,
                    w.week(),
                    u.contract().id(),
                    u.after(),
                    u.now() == ClanContracts.Tier.GOLD ? now : 0);
            progress.put(u.contract().id(), u.after());
        }
        if (chosen == null) {
            ClanContracts.Contract auto = ClanContracts.autoChoice(opts, progress);
            if (auto == null) return;
            if (!lockChoice(c, clanId, w.week(), auto.kind(), "", now)) return;
            ClanRepository.history(c, clanId, "contract_chosen", "", "", auto.id(), now);
            chosen = auto.kind();
        }
        payTiers(c, clanId, readWeek(c, clanId, w.week()), opts, progress, now);
    }

    /** Записать выбор, если контракта ещё нет. false — его уже выбрали (гонка двух офицеров или авто). */
    private static boolean lockChoice(
            Connection c, long clanId, String week, ClanContracts.Kind kind, String by, long now) throws SQLException {
        return ClanRepository.update(
                        c,
                        "UPDATE clan_contracts SET kind = ?, chosen_by = ?, chosen_at = ? WHERE clan_id = ? AND week = ? "
                                + "AND kind = ''",
                        kind.id(),
                        by,
                        now,
                        clanId,
                        week)
                > 0;
    }

    /** Оплатить взятые, но ещё не оплаченные ступени выбранного контракта; каждая ступень — строка журнала. */
    private static void payTiers(
            Connection c,
            long clanId,
            Week w,
            List<ClanContracts.Contract> opts,
            Map<String, Integer> progress,
            long now)
            throws SQLException {
        if (w == null || w.chosen() == null) return;
        ClanContracts.Contract chosen = null;
        for (ClanContracts.Contract o : opts) if (o.kind() == w.chosen()) chosen = o;
        if (chosen == null) return;
        ClanContracts.Tier tier = chosen.tier(progress.getOrDefault(chosen.id(), 0));
        if (tier.ordinal() <= w.paid().ordinal()) return;
        int paid = ClanRepository.update(
                c,
                "UPDATE clan_contracts SET paid = ? WHERE clan_id = ? AND week = ? AND paid = ?",
                tier.ordinal(),
                clanId,
                w.week(),
                w.paid().ordinal());
        if (paid == 0) return; // другой поток уже оплатил
        addXp(c, clanId, ClanContracts.reward(w.paid(), tier), now);
        for (int t = w.paid().ordinal() + 1; t <= tier.ordinal(); t++)
            ClanRepository.history(
                    c, clanId, "contract_tier", "", "", chosen.id() + ":" + ClanContracts.Tier.of(t).id(), now);
    }

    /**
     * Офицер выбирает контракт недели ({@link ClanContracts#chooseDeny}). Уже взятые ступени выбранного варианта
     * оплачиваются сразу. Код отказа или null.
     */
    public static String choose(String uuid, String rawKind, long now) throws SQLException {
        if (!cfg().on(SocialConfig.CLAN_QUESTS)) return "contracts_off";
        try (Connection c = DatabaseManager.getConnection()) {
            long clanId = ClanRepository.clanOf(c, uuid);
            if (clanId == 0) return "not_member";
            Week w = week(c, clanId, now);
            List<ClanContracts.Contract> opts = options(clanId, w);
            ClanContracts.Kind kind = ClanContracts.Kind.byId(rawKind);
            String deny = ClanContracts.chooseDeny(
                    ClanRepository.roleOf(c, uuid, clanId), w.chosen() != null, kind, opts);
            if (deny != null) return deny;
            String nick = ClanRepository.nick(c, uuid);
            if (nick.length() > 32) nick = nick.substring(0, 32);
            if (!lockChoice(c, clanId, w.week(), kind, nick, now)) return "contract_chosen";
            ClanRepository.history(c, clanId, "contract_chosen", nick, "", kind.id(), now);
            payTiers(c, clanId, readWeek(c, clanId, w.week()), opts, progress(c, clanId, w.week()), now);
            return null;
        }
    }

    /**
     * Контракт недели для экрана: варианты с целями ступеней и прогрессом, выбранный вид и кто выбрал, оплаченная
     * ступень, награды ступеней, активные бойцы (снимок недели) и конец недели.
     */
    static Map<String, Object> contractJson(Connection c, ClanRepository.Clan clan, long now) throws SQLException {
        Map<String, Object> out = new LinkedHashMap<>();
        boolean on = cfg().on(SocialConfig.CLAN_QUESTS);
        out.put("enabled", on);
        out.put("endsAt", WeeklyQuests.weekEndsAt(WeeklyQuests.weekStart(now)));
        if (!on) return out;
        Week w = week(c, clan.id(), now);
        out.put("active", w.active());
        out.put("chosen", w.chosen() == null ? "" : w.chosen().id());
        out.put("chosenBy", w.chosenBy());
        out.put("paid", w.paid().id());
        out.put(
                "rewards",
                List.of(
                        ClanContracts.rewardTotal(ClanContracts.Tier.BRONZE),
                        ClanContracts.rewardTotal(ClanContracts.Tier.SILVER),
                        ClanContracts.rewardTotal(ClanContracts.Tier.GOLD)));
        List<Map<String, Object>> list = new ArrayList<>();
        Map<String, Integer> progress = progress(c, clan.id(), w.week());
        for (ClanContracts.Contract o : options(clan.id(), w)) {
            Map<String, Object> x = new LinkedHashMap<>();
            x.put("id", o.id());
            x.put("bronze", o.bronze());
            x.put("silver", o.silver());
            x.put("gold", o.gold());
            x.put("progress", Math.min(o.gold(), progress.getOrDefault(o.id(), 0)));
            list.add(x);
        }
        out.put("options", list);
        return out;
    }

    /**
     * Итог вызова: Elo победителю и проигравшему ({@link ClanLevels#eloGain}, K из настроек), опыт, журнал обоим.
     * Рейтинг меняет только первый вызов пары кланов за неделю ({@link ChallengeRules#rated}); повторный — только
     * опыт. Возвращает изменение рейтинга (0 — не изменился).
     */
    static int challengeResult(Connection c, long winner, long loser, long now) throws SQLException {
        int ra = elo(c, winner), rb = elo(c, loser);
        int ratedThisWeek = ClanRepository.count(
                c,
                "SELECT COUNT(*) FROM clan_challenges WHERE status = 'DONE' AND rated = 1 AND decided_at >= ? AND "
                        + "((from_clan = ? AND to_clan = ?) OR (from_clan = ? AND to_clan = ?))",
                WeeklyQuests.weekStart(now).atStartOfDay(WeeklyQuests.ZONE).toInstant().toEpochMilli(),
                winner,
                loser,
                loser,
                winner);
        int gain = ChallengeRules.rated(ratedThisWeek) ? ClanLevels.eloGain(ra, rb, cfg().get(SocialConfig.ELO_K)) : 0;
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
