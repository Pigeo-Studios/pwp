package com.pigeostudios.pwp.warfare.stats;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.pigeostudios.pwp.warfare.stats.MatchTip.Stats;
import com.pigeostudios.pwp.warfare.stats.MatchTip.Tip;
import org.junit.jupiter.api.Test;

class MatchTipTest {
    /** Средний бой в отряде: был на точке, поднимал, умирал умеренно — совета нет. */
    private static Stats ok() {
        return new Stats(1200, 150, 5, 3, 1, 1, 0, true, false);
    }

    @Test
    void shortOrEmptyMatchHasNoTip() {
        assertEquals(Tip.NONE, MatchTip.choose(null));
        assertEquals(Tip.NONE, MatchTip.choose(new Stats(60, 10, 1, 9, 0, 0, 0, false, false)));
        assertEquals(Tip.NONE, MatchTip.choose(new Stats(1200, 0, 0, 0, 0, 0, 0, false, false)));
    }

    @Test
    void goodGameIsPraisedFirst() {
        assertEquals(Tip.PRAISE, MatchTip.choose(new Stats(1200, MatchTip.GOOD_SCORE, 2, 9, 0, 0, 0, false, false)));
        assertEquals(Tip.PRAISE, MatchTip.choose(new Stats(1200, 40, 1, 9, 0, 0, 0, false, true)));
    }

    @Test
    void noSquadComesBeforeOtherAdvice() {
        assertEquals(Tip.JOIN_SQUAD, MatchTip.choose(new Stats(1200, 40, 1, 9, 0, 0, 0, false, false)));
    }

    @Test
    void manyDeathsWithoutRevivesAsksToRevive() {
        assertEquals(Tip.REVIVE, MatchTip.choose(new Stats(1200, 40, 1, MatchTip.REVIVE_DEATHS, 0, 0, 0, true, false)));
        assertEquals(
                Tip.OBJECTIVE,
                MatchTip.choose(new Stats(1200, 40, 1, MatchTip.REVIVE_DEATHS - 1, 0, 0, 0, true, false)));
    }

    @Test
    void noCaptureNoDefendAsksForObjective() {
        assertEquals(Tip.OBJECTIVE, MatchTip.choose(new Stats(1200, 60, 3, 2, 1, 0, 0, true, false)));
        // защищал точку — на точке был
        assertEquals(Tip.NONE, MatchTip.choose(new Stats(1200, 60, 3, 2, 1, 0, 2, true, false)));
    }

    @Test
    void lonelyDeathsAskToStickTogether() {
        Stats s = new Stats(1200, 120, 3, MatchTip.STICK_DEATHS, 2, 1, 0, true, false);
        assertEquals(Tip.STICK_TOGETHER, MatchTip.choose(s));
        // размен ровный — не про одиночество
        assertEquals(Tip.NONE, MatchTip.choose(new Stats(1200, 120, 5, MatchTip.STICK_DEATHS, 2, 1, 0, true, false)));
    }

    @Test
    void averageGameHasNoTip() {
        assertEquals(Tip.NONE, MatchTip.choose(ok()));
    }

    @Test
    void idsMatchLangKeys() {
        assertEquals("stick_together", Tip.STICK_TOGETHER.id());
        assertEquals("join_squad", Tip.JOIN_SQUAD.id());
    }
}
