package com.pwp.api.progress;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pwp.api.progress.LevelCurve.Level;
import com.pwp.api.progress.WeeklyQuests.Kind;
import com.pwp.api.progress.WeeklyQuests.MatchLine;
import com.pwp.api.progress.WeeklyQuests.Quest;
import com.pwp.api.progress.WeeklyQuests.Update;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Правила этапов 6–7 беты: уровень, задания недели, «Основатель», воронка, удержание. */
class ProgressRulesTest {

    // ===== уровень =====

    @Test
    void levelCostIsLevelTimesThousandLikeCore() {
        assertEquals(1000, LevelCurve.cost(1));
        assertEquals(5000, LevelCurve.cost(5));
        assertEquals(1000, LevelCurve.cost(0), "ниже первого уровня не бывает");
    }

    @Test
    void addCarriesOverflowAcrossLevels() {
        assertEquals(new Level(1, 900), LevelCurve.add(new Level(1, 0), 900));
        assertEquals(new Level(2, 0), LevelCurve.add(new Level(1, 0), 1000));
        // 1→2 стоит 1000, 2→3 — 2000: 3500 = уровень 3 и 500
        assertEquals(new Level(3, 500), LevelCurve.add(new Level(1, 0), 3500));
        assertEquals(new Level(1, 100), LevelCurve.add(new Level(1, 100), -50), "отрицательное не отнимает");
    }

    @Test
    void subtractIsInverseOfAdd() {
        for (int lvl = 1; lvl <= 6; lvl++) {
            for (long xp : new long[] {0, 1, 499, LevelCurve.cost(lvl) - 1}) {
                for (long gained : new long[] {0, 1, 850, 2500, 9000}) {
                    Level before = new Level(lvl, xp);
                    Level after = LevelCurve.add(before, gained);
                    assertEquals(before, LevelCurve.subtract(after, gained), before + " + " + gained);
                }
            }
        }
        assertEquals(new Level(1, 0), LevelCurve.subtract(new Level(1, 200), 5000), "не ниже первого");
    }

    @Test
    void levelFractionAndToNext() {
        Level l = new Level(3, 1500);
        assertEquals(0.5F, l.fraction(), 1e-6);
        assertEquals(1500, l.toNext());
    }

    // ===== задания недели =====

    private static long msk(int y, int m, int d, int h, int min) {
        return ZonedDateTime.of(y, m, d, h, min, 0, 0, WeeklyQuests.ZONE)
                .toInstant()
                .toEpochMilli();
    }

    @Test
    void weekStartsMondayMoscow() {
        // 30.11.2026 — понедельник
        assertEquals(DayOfWeek.MONDAY, LocalDate.of(2026, 11, 30).getDayOfWeek());
        assertEquals(LocalDate.of(2026, 11, 30), WeeklyQuests.weekStart(msk(2026, 11, 30, 0, 0)));
        assertEquals(LocalDate.of(2026, 11, 30), WeeklyQuests.weekStart(msk(2026, 12, 6, 23, 59)));
        assertEquals(LocalDate.of(2026, 11, 23), WeeklyQuests.weekStart(msk(2026, 11, 29, 23, 59)));
        // воскресенье 23:30 по UTC = понедельник 02:30 по Москве — уже новая неделя
        long utcSunday = ZonedDateTime.of(2026, 11, 29, 23, 30, 0, 0, ZoneId.of("UTC"))
                .toInstant()
                .toEpochMilli();
        assertEquals(LocalDate.of(2026, 11, 30), WeeklyQuests.weekStart(utcSunday));
        assertEquals(msk(2026, 12, 7, 0, 0), WeeklyQuests.weekEndsAt(LocalDate.of(2026, 11, 30)));
    }

    @Test
    void threeQuestsSameForAllWithMatchesCombatTeamwork() {
        Set<Kind> combat = new HashSet<>();
        Set<Kind> team = new HashSet<>();
        LocalDate w = LocalDate.of(2026, 11, 30);
        for (int i = 0; i < 8; i++) {
            List<Quest> q = WeeklyQuests.forWeek(w.plusWeeks(i));
            assertEquals(3, q.size());
            assertEquals(Kind.MATCHES, q.get(0).kind());
            assertTrue(EnumSet.of(Kind.KILLS, Kind.CAPTURES).contains(q.get(1).kind()));
            assertTrue(
                    EnumSet.of(Kind.REVIVES, Kind.LOGISTICS).contains(q.get(2).kind()));
            combat.add(q.get(1).kind());
            team.add(q.get(2).kind());
            assertEquals(3, new HashSet<>(q.stream().map(Quest::id).toList()).size(), "id уникальны в неделе");
            assertEquals(q, WeeklyQuests.forWeek(w.plusWeeks(i)), "детерминировано");
        }
        assertEquals(2, combat.size(), "бой чередуется");
        assertEquals(2, team.size(), "командная работа чередуется");
        // за 4 недели — все 4 сочетания
        Set<String> combos = new HashSet<>();
        for (int i = 0; i < 4; i++) {
            List<Quest> q = WeeklyQuests.forWeek(w.plusWeeks(i));
            combos.add(q.get(1).id() + "+" + q.get(2).id());
        }
        assertEquals(4, combos.size());
    }

    @Test
    void gainFromMatchCounters() {
        MatchLine m = new MatchLine(7, 2, 3, 25, 25 * 60, "micro");
        assertEquals(1, WeeklyQuests.gain(Kind.MATCHES, m));
        assertEquals(7, WeeklyQuests.gain(Kind.KILLS, m));
        assertEquals(2, WeeklyQuests.gain(Kind.CAPTURES, m));
        assertEquals(3, WeeklyQuests.gain(Kind.REVIVES, m));
        assertEquals(25, WeeklyQuests.gain(Kind.LOGISTICS, m));
        MatchLine shortOne = new MatchLine(1, 0, 0, 0, WeeklyQuests.MIN_MATCH_SECONDS - 1, "warmup");
        assertEquals(0, WeeklyQuests.gain(Kind.MATCHES, shortOne), "короткий матч не «сыгран»");
        assertEquals(1, WeeklyQuests.gain(Kind.KILLS, shortOne), "но убийства в нём считаются");
        MatchLine training = new MatchLine(50, 5, 5, 100, 3600, "TRAINING");
        for (Kind k : Kind.values()) assertEquals(0, WeeklyQuests.gain(k, training), "стрельбище не в зачёт");
        assertEquals(0, WeeklyQuests.gain(Kind.KILLS, new MatchLine(-3, 0, 0, 0, 0, "aas")));
    }

    @Test
    void applyCapsAtTargetAndRewardsOnce() {
        List<Quest> quests = WeeklyQuests.forWeek(LocalDate.of(2026, 11, 30));
        Map<String, Integer> progress = new HashMap<>();
        MatchLine big = new MatchLine(100, 100, 100, 1000, 3600, "aas");
        List<Update> first = WeeklyQuests.apply(quests, progress, big);
        // матчи: 0 → 1 (цель 5), бой и командная — сразу до цели
        assertEquals(1, first.get(0).after());
        assertFalse(first.get(0).justDone());
        for (int i = 1; i < 3; i++) {
            assertEquals(quests.get(i).target(), first.get(i).after(), "не выше цели");
            assertTrue(first.get(i).justDone());
        }
        for (Update u : first) progress.put(u.quest().id(), u.after());
        List<Update> second = WeeklyQuests.apply(quests, progress, big);
        assertFalse(second.get(1).justDone(), "выполненное второй раз награды не даёт");
        assertEquals(second.get(1).before(), second.get(1).after());
        // пятый матч закрывает «сыграть 5 матчей»
        progress.put("matches", 4);
        Update fifth = WeeklyQuests.apply(quests, progress, big).get(0);
        assertTrue(fifth.justDone());
        assertTrue(fifth.done());
    }

    @Test
    void kindIdsRoundTrip() {
        for (Kind k : Kind.values()) assertEquals(k, Kind.byId(k.id()));
        assertNull(Kind.byId("nope"));
    }

    // ===== «Основатель» =====

    @Test
    void founderOnlyWhileBetaConfigured() {
        long now = msk(2026, 12, 10, 12, 0);
        assertFalse(FounderAward.eligible("aas", now, ""), "пусто — выключено");
        assertFalse(FounderAward.eligible("aas", now, "не дата"));
        assertTrue(FounderAward.eligible("aas", now, "2026-12-10"), "последний день включительно");
        assertTrue(FounderAward.eligible("warmup", now, "2026-12-31"), "разминка — тоже матч беты");
        assertFalse(FounderAward.eligible("training", now, "2026-12-31"), "стрельбище — не матч");
        assertFalse(FounderAward.eligible("aas", msk(2026, 12, 11, 0, 0), "2026-12-10"), "после беты — нет");
    }

    // ===== воронка =====

    @Test
    void funnelCountsReachedAndSequential() {
        var a = EnumSet.allOf(Funnel.Step.class);
        var b = EnumSet.of(Funnel.Step.LOBBY, Funnel.Step.VOTE, Funnel.Step.TEAM);
        // c пропустил голосование (голосования не было) — голос необязателен, дальше считается
        var c = EnumSet.of(Funnel.Step.LOBBY, Funnel.Step.TEAM, Funnel.Step.SQUAD);
        // d взял кит без отряда — до кита дошёл, в воронке после отряда — нет
        var d = EnumSet.of(Funnel.Step.LOBBY, Funnel.Step.TEAM, Funnel.Step.KIT);
        var rows = Funnel.count(List.of(a, b, c, d));
        assertEquals(4, rows.get(Funnel.Step.LOBBY).reached());
        assertEquals(4, rows.get(Funnel.Step.LOBBY).funnel());
        assertEquals(2, rows.get(Funnel.Step.VOTE).funnel());
        assertEquals(4, rows.get(Funnel.Step.TEAM).reached());
        assertEquals(4, rows.get(Funnel.Step.TEAM).funnel(), "голос не обязателен");
        assertEquals(2, rows.get(Funnel.Step.SQUAD).funnel());
        assertEquals(2, rows.get(Funnel.Step.KIT).reached());
        assertEquals(1, rows.get(Funnel.Step.KIT).funnel(), "d без отряда");
        assertEquals(1, rows.get(Funnel.Step.DEPLOY).funnel());
        assertTrue(Funnel.Step.VOTE.optional());
        assertFalse(Funnel.Step.SQUAD.optional());
        for (Funnel.Step s : Funnel.Step.values()) assertEquals(s, Funnel.Step.byId(s.id()));
    }

    // ===== D1/D7 =====

    @Test
    void retentionCountsOnlyFinishedDays() {
        LocalDate d0 = LocalDate.of(2026, 12, 1);
        Map<String, LocalDate> first = Map.of(
                "a", d0, "b", d0, "c", d0.plusDays(5), "d", d0.plusDays(9)); // день 1 у d — сегодня, не закончился
        Map<String, Set<LocalDate>> play = Map.of(
                "a", Set.of(d0, d0.plusDays(1), d0.plusDays(7)),
                "b", Set.of(d0, d0.plusDays(2)),
                "c", Set.of(d0.plusDays(6)),
                "d", Set.of(d0.plusDays(10)));
        LocalDate today = d0.plusDays(10);
        Retention.Result d1 = Retention.compute(1, first, play, d0, today, today);
        assertEquals(3, d1.cohort(), "a, b, c; у d день 1 = сегодня");
        assertEquals(2, d1.returned(), "a и c");
        Retention.Result d7 = Retention.compute(7, first, play, d0, today, today);
        assertEquals(2, d7.cohort(), "a, b (у c день 7 ещё впереди)");
        assertEquals(1, d7.returned());
        assertEquals(0.5, d7.rate(), 1e-9);
        assertEquals(0, Retention.compute(1, Map.of(), play, d0, today, today).rate());
        assertEquals(
                1,
                Retention.compute(1, first, play, d0.plusDays(3), today, today).cohort(),
                "окно когорты по дню первого захода");
    }
}
