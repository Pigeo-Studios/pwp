package com.pwp.api.progress;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pwp.api.cosmetics.CosmeticRules;
import com.pwp.api.progress.FirstBattle.Step;
import com.pwp.api.progress.FirstBattle.Update;
import com.pwp.api.progress.WeeklyQuests.MatchLine;
import java.time.DayOfWeek;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Задание новичка «Первый бой»: кто новичок, что засчитывается, когда выполнено и чем награждается. */
class FirstBattleTest {
    private static final int FULL = WeeklyQuests.MIN_MATCH_SECONDS;

    private static MatchLine line(int revives, int captures, int durationSec, String mode) {
        return new MatchLine(0, captures, revives, 0, durationSec, mode);
    }

    private static Map<String, Integer> store(List<Update> ups) {
        Map<String, Integer> m = new HashMap<>();
        for (Update u : ups) m.put(u.step().id(), u.after() ? 1 : 0);
        return m;
    }

    @Test
    void newbieUntilFiveMatches() {
        assertTrue(FirstBattle.newbie(0));
        assertTrue(FirstBattle.newbie(FirstBattle.NEWBIE_MATCHES - 1));
        assertFalse(FirstBattle.newbie(FirstBattle.NEWBIE_MATCHES));
    }

    @Test
    void stepsCountFromMatchCounters() {
        MatchLine m = line(1, 0, FULL - 1, "aas");
        assertTrue(FirstBattle.gain(Step.REVIVE, m));
        assertFalse(FirstBattle.gain(Step.CAPTURE, m));
        assertFalse(FirstBattle.gain(Step.MATCH, m), "короткий матч — не сыгранный");
        assertTrue(FirstBattle.gain(Step.MATCH, line(0, 0, FULL, "warmup")), "разминка в зачёт, как задания недели");
        assertFalse(FirstBattle.gain(Step.REVIVE, line(3, 3, FULL, "training")), "стрельбище не в зачёт");
        assertFalse(FirstBattle.gain(Step.REVIVE, null));
    }

    @Test
    void doneAfterAllStepsAcrossMatchesOnce() {
        Map<String, Integer> p = new HashMap<>();
        List<Update> first = FirstBattle.apply(p, line(1, 0, FULL, "aas"));
        assertFalse(FirstBattle.justDone(first));
        p = store(first);
        assertTrue(FirstBattle.has(p, Step.REVIVE));
        assertFalse(FirstBattle.done(p));

        // второй матч без подъёмов: шаг подъёма не теряется, захват закрывает задание
        List<Update> second = FirstBattle.apply(p, line(0, 2, FULL, "raas"));
        assertTrue(second.stream().allMatch(Update::after));
        assertTrue(FirstBattle.justDone(second));
        p = store(second);
        assertTrue(FirstBattle.done(p));

        // дальше — выполнено, титул второй раз не выдаётся
        List<Update> third = FirstBattle.apply(p, line(5, 5, FULL, "aas"));
        assertFalse(FirstBattle.justDone(third));
        assertTrue(third.stream().noneMatch(Update::changed));
    }

    @Test
    void allInOneMatchIsJustDone() {
        assertTrue(FirstBattle.justDone(FirstBattle.apply(Map.of(), line(1, 1, FULL, "micro"))));
        assertFalse(FirstBattle.justDone(List.of()), "пустой список — не выполнение");
    }

    @Test
    void stepIdsFitStorageAndParse() {
        for (Step s : Step.values()) {
            assertTrue(s.id().length() <= 24, "quest_id VARCHAR(24): " + s.id());
            assertEquals(s, Step.byId(s.id().toUpperCase()));
            for (WeeklyQuests.Kind k : WeeklyQuests.Kind.values()) assertFalse(s.id().equals(k.id()));
        }
        assertNull(Step.byId("kills"));
        assertNull(Step.byId(null));
        assertEquals(DayOfWeek.MONDAY, FirstBattle.STORE_WEEK.getDayOfWeek());
        assertTrue(FirstBattle.STORE_WEEK.isBefore(WeeklyQuests.EPOCH_MONDAY));
    }

    @Test
    void rewardIsEarnedTitleGrantedOnlyByCore() {
        CosmeticRules.Earned e = CosmeticRules.earned(FirstBattle.TITLE_ID);
        assertNotNull(e, "титул «Первый бой» — строка EARNED");
        assertEquals(CosmeticRules.TITLE, e.slot());
        assertEquals(CosmeticRules.Track.FIRST_BATTLE, e.track());
        assertFalse(e.track().counted(), "не от счётчиков: выдаёт core по заданию, не checkEarned");
        assertTrue(CosmeticRules.reserved(FirstBattle.TITLE_ID));
        // даже с огромной статистикой checkEarned его не выдаёт
        CosmeticRules.Progress rich = new CosmeticRules.Progress(
                99,
                new CosmeticRules.Mastery(9999, 9999, 9999),
                Map.of("captures", 9999L, "matches_played", 9999L),
                Map.of(),
                999);
        assertTrue(CosmeticRules.due(rich, Set.of()).stream()
                .noneMatch(x -> x.skinId().equals(FirstBattle.TITLE_ID)));
        assertEquals(
                "first_battle", CosmeticRules.howToGet(FirstBattle.TITLE_ID, 0).kind());
    }
}
