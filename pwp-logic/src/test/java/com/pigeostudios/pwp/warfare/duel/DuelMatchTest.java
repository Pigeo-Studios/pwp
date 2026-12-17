package com.pigeostudios.pwp.warfare.duel;

import static org.junit.jupiter.api.Assertions.*;

import com.pigeostudios.pwp.warfare.duel.DuelMatch.Event;
import com.pigeostudios.pwp.warfare.duel.DuelMatch.Phase;
import com.pigeostudios.pwp.warfare.duel.DuelMatch.Side;
import org.junit.jupiter.api.Test;

/** Раунды дуэли: отсчёт, бой, очко за «смерть» и по времени, серия до N побед, ничьи, сдача. */
class DuelMatchTest {
    private static final DuelRules.Settings BO3 = DuelRules.Settings.same("russia", "Rifleman", 2, 60);

    /** Дотикать до смены фазы. */
    private static long until(DuelMatch m, long now, Event want) {
        for (long t = now; t < now + 20 * 600; t++) {
            Event e = m.tick(t, 1, 1);
            if (e == null) continue;
            assertEquals(want, e);
            return t;
        }
        fail("не дождались " + want);
        return now;
    }

    @Test
    void countdownThenFightNoDamageBefore() {
        DuelMatch m = DuelMatch.start("a", "b", BO3, 0);
        assertEquals(Phase.COUNTDOWN, m.phase());
        assertFalse(m.fighting());
        assertNull(m.killed("a", 10), "в отсчёте «смерть» не считается");
        assertNull(m.tick(DuelRules.COUNTDOWN_TICKS - 1, 1, 1));
        assertEquals(Event.FIGHT, m.tick(DuelRules.COUNTDOWN_TICKS, 1, 1));
        assertTrue(m.fighting());
        assertEquals(DuelRules.COUNTDOWN_TICKS + 60 * 20, m.phaseUntil(), "раунд — заданное время");
    }

    @Test
    void killGivesPointAndNextRoundStarts() {
        DuelMatch m = DuelMatch.start("a", "b", BO3, 0);
        long t = until(m, 0, Event.FIGHT);
        assertEquals(Event.ROUND_END, m.killed("b", t + 5));
        assertEquals(Side.A, m.lastRound());
        assertFalse(m.lastByTime());
        assertArrayEquals(new int[] {1, 0}, m.score("a"));
        assertArrayEquals(new int[] {0, 1}, m.score("b"), "счёт глазами второго");
        assertFalse(m.fighting(), "после раунда урона нет");
        t = until(m, t + 5, Event.ROUND_START);
        assertEquals(2, m.round());
        assertEquals(Phase.COUNTDOWN, m.phase());
    }

    @Test
    void bestOfThreeEndsAtTwoWins() {
        DuelMatch m = DuelMatch.start("a", "b", BO3, 0);
        long t = until(m, 0, Event.FIGHT);
        m.killed("b", t);
        t = until(m, t, Event.ROUND_START);
        t = until(m, t, Event.FIGHT);
        assertEquals(Event.RESULT, m.killed("b", t));
        assertEquals(Side.A, m.winner());
        assertEquals("a", m.player(m.winner()));
        assertNull(m.killed("a", t + 1), "после итога очков нет");
        until(m, t, Event.DONE);
        assertEquals(Phase.DONE, m.phase());
    }

    @Test
    void timeoutGoesToHealthierOrDraw() {
        DuelMatch m = DuelMatch.start("a", "b", BO3, 0);
        long t = until(m, 0, Event.FIGHT);
        long end = m.phaseUntil();
        assertNull(m.tick(end - 1, 0.3, 0.9));
        assertEquals(Event.ROUND_END, m.tick(end, 0.3, 0.9));
        assertEquals(Side.B, m.lastRound());
        assertTrue(m.lastByTime());
        t = until(m, end, Event.ROUND_START);
        t = until(m, t, Event.FIGHT);
        end = m.phaseUntil();
        assertEquals(Event.ROUND_END, m.tick(end, 0.52, 0.5), "разница меньше порога — ничья");
        assertEquals(Side.DRAW, m.lastRound());
        assertArrayEquals(new int[] {0, 1}, m.score("a"));
    }

    @Test
    void endlessDrawsCappedThenLeaderWins() {
        DuelRules.Settings bo1 = DuelRules.Settings.same("russia", "Rifleman", 1, 60);
        assertEquals(1 + DuelRules.MAX_DRAWS, bo1.maxRounds());
        DuelMatch m = DuelMatch.start("a", "b", bo1, 0);
        long t = 0;
        for (int r = 1; r <= bo1.maxRounds(); r++) {
            while (!m.fighting()) m.tick(t++, 1, 1);
            assertEquals(r, m.round());
            long end = m.phaseUntil();
            Event e = m.tick(end, 1, 1);
            assertEquals(r < bo1.maxRounds() ? Event.ROUND_END : Event.RESULT, e, "раунд " + r);
            t = end;
        }
        assertEquals(Side.DRAW, m.winner(), "все раунды вничью — ничья серии");
    }

    @Test
    void forfeitLosesAtOnceEvenInCountdown() {
        DuelMatch m = DuelMatch.start("a", "b", BO3, 0);
        assertEquals(Event.RESULT, m.forfeit("a", 5));
        assertEquals(Side.B, m.winner());
        assertTrue(m.forfeited());
        assertNull(m.forfeit("b", 6), "решённую не сдать");
        assertNull(m.forfeit("x", 6), "чужой не сдаёт");
        assertEquals(Event.DONE, m.tick(5 + DuelRules.RESULT_TICKS, 1, 1));
    }

    @Test
    void sidesAndOpponents() {
        DuelMatch m = DuelMatch.start("a", "b", BO3, 0);
        assertEquals("b", m.opponent("a"));
        assertEquals("a", m.opponent("b"));
        assertNull(m.opponent("c"));
        assertEquals(Side.B, m.sideOf("b"));
        assertNull(m.sideOf("c"));
        assertThrows(IllegalArgumentException.class, () -> DuelMatch.start("a", "a", BO3, 0));
    }

    @Test
    void settingsSnapToAllowedAndCleanName() {
        DuelRules.Settings s = DuelRules.Settings.of(
                "  Моя\u00a7c   комната\n", null, 0L, " usa ", "Medic", "russia", "Sniper", 9, 5, false);
        assertEquals("Моя комната", s.name(), "без §-кодов и переносов, пробелы сжаты");
        assertEquals(DuelDesign.WAREHOUSE, s.design());
        assertEquals("usa", s.factionA());
        assertEquals(3, s.wins());
        assertEquals(60, s.roundSeconds());
        assertFalse(s.sameKits());
        assertArrayEquals(new String[] {"russia", "Sniper"}, s.kit(1));
        assertTrue(s.hasKits());
        assertFalse(s.open());
        assertEquals(120, DuelRules.Settings.same("u", "k", 2, 130).roundSeconds());
        assertTrue(DuelRules.Settings.same("u", "k", 2, 130).sameKits());
        assertFalse(DuelRules.Settings.same("", "k", 1, 60).hasKits());
        String longName = "x".repeat(DuelRules.NAME_MAX + 10);
        assertEquals("", DuelRules.Settings.same("u", "k", 1, 60).name(), "без имени — подпись по умолчанию");
        assertEquals(
                DuelRules.NAME_MAX,
                DuelRules.Settings.of(longName, null, 0L, "u", "k", "u", "k", 1, 60, true)
                        .name()
                        .length());
    }
}
