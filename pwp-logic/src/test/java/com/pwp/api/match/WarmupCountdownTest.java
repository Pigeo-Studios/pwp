package com.pwp.api.match;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.pwp.api.match.WarmupCountdown.Event;
import com.pwp.api.progress.StatModes;
import org.junit.jupiter.api.Test;

class WarmupCountdownTest {
    private static final long SEC = 20;
    private static final int SIX = Seeding.WARMUP_BELOW;

    @Test
    void sixPlayersPlayThreeMoreMinutesWithReminders() {
        var c = new WarmupCountdown();
        assertEquals(new WarmupCountdown.Step(Event.STARTED, 180), c.step(0, true, SIX));
        assertEquals(Event.NONE, c.step(1 * SEC, true, SIX).event());
        assertEquals(Event.NONE, c.step(119 * SEC, true, SIX).event());
        assertEquals(new WarmupCountdown.Step(Event.REMINDER, 60), c.step(120 * SEC, true, SIX));
        assertEquals(Event.NONE, c.step(121 * SEC, true, SIX).event(), "напоминание один раз");
        assertEquals(new WarmupCountdown.Step(Event.REMINDER, 10), c.step(170 * SEC, true, SIX));
        assertEquals(Event.NONE, c.step(179 * SEC, true, SIX).event());
        assertEquals(Event.FINISHED, c.step(180 * SEC, true, SIX).event());
        assertEquals(Event.NONE, c.step(181 * SEC, true, SIX).event(), "конец — один раз");
    }

    @Test
    void tailShrinksWithOnline() {
        assertEquals(180, WarmupCountdown.secondsFor(6));
        assertEquals(180, WarmupCountdown.secondsFor(7));
        assertEquals(120, WarmupCountdown.secondsFor(8));
        assertEquals(120, WarmupCountdown.secondsFor(11));
        assertEquals(60, WarmupCountdown.secondsFor(12));
        assertEquals(60, WarmupCountdown.secondsFor(40));
    }

    @Test
    void twelvePlayersEndInAMinuteWithoutSixtySecondReminder() {
        var c = new WarmupCountdown();
        assertEquals(new WarmupCountdown.Step(Event.STARTED, 60), c.step(0, true, 12));
        assertEquals(Event.NONE, c.step(1 * SEC, true, 12).event(), "«осталась минута» уже сказано стартом");
        assertEquals(new WarmupCountdown.Step(Event.REMINDER, 10), c.step(50 * SEC, true, 12));
        assertEquals(Event.FINISHED, c.step(60 * SEC, true, 12).event());
    }

    @Test
    void newcomersShortenButNeverExtend() {
        var c = new WarmupCountdown();
        assertEquals(Event.STARTED, c.step(0, true, SIX).event());
        // через 30 с набралось 12: осталось 150 с → 60 с
        assertEquals(new WarmupCountdown.Step(Event.SHORTENED, 60), c.step(30 * SEC, true, 12));
        assertEquals(Event.NONE, c.step(31 * SEC, true, 12).event());
        // ушли до 6 — конец не отодвигается
        assertEquals(Event.REMINDER, c.step(80 * SEC, true, SIX).event());
        assertEquals(Event.FINISHED, c.step(90 * SEC, true, SIX).event());
    }

    @Test
    void smallGainDoesNotSpamShortening() {
        var c = new WarmupCountdown();
        c.step(0, true, 7);
        // 8 игроков через 70 с: осталось 110 ≤ 120 — сокращать нечего
        assertEquals(Event.NONE, c.step(70 * SEC, true, 8).event());
    }

    @Test
    void waitsForBattleStart() {
        var c = new WarmupCountdown();
        assertEquals(Event.NONE, c.step(0, false, SIX).event());
        assertEquals(Event.STARTED, c.step(90 * SEC, true, SIX).event());
        assertEquals(Event.NONE, c.step(180 * SEC, true, SIX).event(), "отсчёт — от GO, не от входа шестого");
        assertEquals(Event.REMINDER, c.step(210 * SEC, true, SIX).event());
    }

    @Test
    void leaverCancelsAndNextCountdownIsFull() {
        var c = new WarmupCountdown();
        assertEquals(Event.NONE, c.step(0, true, SIX - 1).event());
        c.step(SEC, true, SIX);
        assertEquals(Event.CANCELLED, c.step(100 * SEC, true, SIX - 1).event());
        assertEquals(Event.NONE, c.step(101 * SEC, true, SIX - 1).event());
        assertEquals(new WarmupCountdown.Step(Event.STARTED, 180), c.step(200 * SEC, true, SIX));
        assertEquals(Event.NONE, c.step(300 * SEC, true, SIX).event());
    }

    @Test
    void pauseStopsCountdown() {
        var c = new WarmupCountdown();
        assertEquals(Event.STARTED, c.step(0, true, SIX).event());
        c.step(100 * SEC, true, SIX);
        // перемирие 2 минуты: отсчёт стоит, напоминаний и конца нет
        for (long t = 101; t <= 220; t++)
            assertEquals(Event.NONE, c.step(t * SEC, true, SIX, true).event());
        assertEquals(Event.NONE, c.step(230 * SEC, true, SIX).event(), "3 минуты боя ещё не прошли");
        assertEquals(new WarmupCountdown.Step(Event.REMINDER, 60), c.step(240 * SEC, true, SIX));
        assertEquals(Event.FINISHED, c.step(300 * SEC, true, SIX).event());
    }

    @Test
    void clockFormat() {
        assertEquals("5:00", WarmupCountdown.clock(300));
        assertEquals("1:00", WarmupCountdown.clock(60));
        assertEquals("0:09", WarmupCountdown.clock(9));
    }

    /** Core не видит GameModes — его список режимов без статистики должен совпадать с режимами без счёта. */
    @Test
    void statModesMatchUnscoredModes() {
        for (GameModes.Mode m : GameModes.all()) {
            assertEquals(!GameModes.isUnscored(m.id()), StatModes.counts(m.id()), m.id());
        }
        assertEquals(false, StatModes.counts(" Warmup"));
        assertEquals(true, StatModes.counts(null));
    }
}
