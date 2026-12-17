package com.pwp.core.progress;

import com.pwp.api.progress.FirstBattle;
import com.pwp.api.progress.FounderAward;
import com.pwp.api.progress.LevelCurve;
import com.pwp.api.progress.WeeklyQuests;
import com.pwp.api.progress.WeeklyQuests.MatchLine;
import com.pwp.api.progress.WeeklyQuests.Quest;
import com.pwp.api.progress.WeeklyQuests.Update;
import com.pwp.core.db.CurrencyRepository;
import com.pwp.core.db.LogRepository;
import com.pwp.core.db.ProgressRepository;
import com.pwp.core.db.XpRepository;
import com.pwp.core.model.MatchPlayer;
import com.pwp.core.model.MatchResult;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Задания недели и «Основатель» при записи итогов матча (этап 6 беты): прогресс начисляет core, а не клиент и не
 * сервер матча. Правила — {@link WeeklyQuests}/{@link FounderAward} (pwp-logic, общие с модами). Сбой одного игрока
 * не мешает остальным и не отменяет запись матча.
 */
public final class QuestService {
    private static final Logger LOG = LoggerFactory.getLogger(QuestService.class);

    private QuestService() {}

    /** Задание для ответа: экран итогов и карточка «Задания». */
    public record QuestView(
            String id,
            String kind,
            int target,
            int progress,
            boolean done,
            boolean justDone,
            int rewardXp,
            int rewardCoins) {}

    /** Итог по игроку: задания, выданная за них награда, «Основатель» (new / owned / null — бета не идёт). */
    public record Outcome(List<QuestView> quests, long rewardXp, long rewardCoins, String founder) {}

    /** Игрок сыграл за команду (не наблюдатель, не «NONE»). */
    public static boolean played(MatchPlayer p) {
        if (p == null || p.uuid == null || p.uuid.isBlank()) return false;
        String t = p.team == null ? "" : p.team.toUpperCase(Locale.ROOT);
        return t.equals("BLUE") || t.equals("RED");
    }

    public static MatchLine line(MatchResult m, MatchPlayer p) {
        return new MatchLine(
                p.kills + p.vehicleKills, p.captures, p.revives, p.logisticsPoints, m.durationSeconds, m.mode);
    }

    /** Применить матч ко всем игрокам. {@code founderUntil} — {@code beta.founderUntil} конфига core. */
    public static Map<String, Outcome> applyMatch(MatchResult m, long now, String founderUntil) {
        Map<String, Outcome> out = new LinkedHashMap<>();
        if (m == null || m.players == null) return out;
        LocalDate week = WeeklyQuests.weekStart(now);
        List<Quest> quests = WeeklyQuests.forWeek(week);
        boolean founder = FounderAward.eligible(m.mode, now, founderUntil);
        for (MatchPlayer p : m.players) {
            if (!played(p)) continue;
            try {
                out.put(p.uuid, applyPlayer(p.uuid, line(m, p), week, quests, now, founder));
            } catch (Exception e) {
                LOG.warn("Задания: игрок {} не обновлён: {}", p.uuid, e.getMessage());
            }
            if (p.bot) continue;
            try {
                applyFirstBattle(p.uuid, line(m, p), now);
            } catch (Exception e) {
                LOG.warn("«Первый бой»: игрок {} не обновлён: {}", p.uuid, e.getMessage());
            }
        }
        return out;
    }

    /** Сыграно матчей по статистике ({@code player_stats}, без разминки); нет строки — 0. */
    static int matchesPlayed(String uuid) throws Exception {
        com.pwp.core.model.PlayerStats s = com.pwp.core.db.PlayerRepository.getStats(uuid);
        return s == null ? 0 : s.matchesPlayed;
    }

    /**
     * Задание новичка «Первый бой» ({@link FirstBattle}): шаги — из записи матча (статистика этого матча приходит
     * позже, поэтому «новичок» — по матчам до него), титул — один раз; не выданный из-за сбоя титул догоняет
     * следующий матч. true — выполнено этим матчем.
     */
    static boolean applyFirstBattle(String uuid, MatchLine line, long now) throws Exception {
        Map<String, Integer> progress = ProgressRepository.questProgress(uuid, FirstBattle.STORE_WEEK);
        if (FirstBattle.done(progress)) {
            if (!ProgressRepository.hasItem(uuid, FirstBattle.TITLE_ID)) {
                CosmeticAwards.grantQuestReward(uuid, FirstBattle.TITLE_ID);
            }
            return false;
        }
        if (!FirstBattle.newbie(matchesPlayed(uuid))) return false;
        List<FirstBattle.Update> updates = FirstBattle.apply(progress, line);
        for (FirstBattle.Update u : updates) {
            if (u.changed()) ProgressRepository.saveQuest(uuid, FirstBattle.STORE_WEEK, u.step().id(), 1, 1, now, now);
        }
        boolean just = FirstBattle.justDone(updates);
        if (just) CosmeticAwards.grantQuestReward(uuid, FirstBattle.TITLE_ID);
        return just;
    }

    /**
     * «Первый бой» для карточки «Задания»: {@code {done, steps: [{id, done}], reward}}; не новичку — null (блока
     * нет). Выполненное показывается отмеченным, пока игрок новичок.
     */
    static Map<String, Object> firstBattle(String uuid) throws Exception {
        if (!FirstBattle.newbie(matchesPlayed(uuid))) return null;
        Map<String, Integer> progress = ProgressRepository.questProgress(uuid, FirstBattle.STORE_WEEK);
        List<Map<String, Object>> steps = new ArrayList<>();
        for (FirstBattle.Step s : FirstBattle.Step.values()) {
            Map<String, Object> st = new LinkedHashMap<>();
            st.put("id", s.id());
            st.put("done", FirstBattle.has(progress, s));
            steps.add(st);
        }
        Map<String, Object> o = new LinkedHashMap<>();
        o.put("done", FirstBattle.done(progress));
        o.put("steps", steps);
        o.put("reward", FirstBattle.TITLE_ID);
        return o;
    }

    private static Outcome applyPlayer(
            String uuid, MatchLine line, LocalDate week, List<Quest> quests, long now, boolean founder)
            throws Exception {
        Map<String, Integer> progress = ProgressRepository.questProgress(uuid, week);
        List<Update> updates = WeeklyQuests.apply(quests, progress, line);
        long xp = 0, coins = 0;
        List<QuestView> views = new ArrayList<>();
        for (Update u : updates) {
            Quest q = u.quest();
            if (u.after() != u.before() || !progress.containsKey(q.id())) {
                ProgressRepository.saveQuest(
                        uuid, week, q.id(), u.after(), q.target(), u.justDone() ? now : 0, now);
            }
            if (u.justDone()) {
                xp += q.rewardXp();
                coins += q.rewardCoins();
            }
            views.add(view(u.quest(), u.after(), u.justDone()));
        }
        if (xp > 0) {
            XpRepository.addXp(uuid, xp);
            LogRepository.log(uuid, "XP_ADD", xp, "{\"reason\":\"WEEKLY_QUEST\"}");
        }
        if (coins > 0) {
            CurrencyRepository.add(uuid, coins);
            LogRepository.log(uuid, "COINS_ADD", coins, "{\"reason\":\"WEEKLY_QUEST\"}");
        }
        String f = null;
        if (founder) f = ProgressRepository.grantFounder(uuid) ? "new" : "owned";
        return new Outcome(views, xp, coins, f);
    }

    public static QuestView view(Quest q, int progress, boolean justDone) {
        int p = Math.max(0, Math.min(q.target(), progress));
        return new QuestView(
                q.id(), q.kind().id(), q.target(), p, p >= q.target(), justDone, q.rewardXp(), q.rewardCoins());
    }

    /** Задания недели игрока (для карточки «Задания»): прогресс из БД, остальное — правила. */
    public static Map<String, Object> current(String uuid, long now) throws Exception {
        LocalDate week = WeeklyQuests.weekStart(now);
        Map<String, Integer> progress = ProgressRepository.questProgress(uuid, week);
        List<QuestView> views = new ArrayList<>();
        for (Quest q : WeeklyQuests.forWeek(week)) views.add(view(q, progress.getOrDefault(q.id(), 0), false));
        Map<String, Object> o = new LinkedHashMap<>();
        o.put("weekStart", week.toString());
        o.put("endsAt", WeeklyQuests.weekEndsAt(week));
        o.put("quests", views);
        XpRepository.XpData xp = XpRepository.get(uuid);
        LevelCurve.Level lvl = xp == null ? new LevelCurve.Level(1, 0) : new LevelCurve.Level(xp.level, xp.xp);
        o.put("level", level(lvl));
        o.put("founder", ProgressRepository.hasItem(uuid, FounderAward.ITEM_ID));
        Map<String, Object> first = firstBattle(uuid);
        if (first != null) o.put("firstBattle", first);
        return o;
    }

    public static Map<String, Object> level(LevelCurve.Level l) {
        Map<String, Object> o = new LinkedHashMap<>();
        o.put("level", l.level());
        o.put("xp", l.xp());
        o.put("cost", l.cost());
        return o;
    }
}
