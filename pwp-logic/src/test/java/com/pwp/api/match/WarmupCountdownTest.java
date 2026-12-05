package com.pwp.api.match;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.pwp.api.match.WarmupCountdown.Event;
import com.pwp.api.progress.StatModes;
import org.junit.jupiter.api.Test;

class WarmupCountdownTest {
    private static final long SEC = 20;

    @Test
    void playsFiveMoreMinutesWithReminders() {
        var c = new WarmupCountdown();
        assertEquals(new WarmupCountdown.Step(Event.STARTED, 300), c.step(0, true, true));
        assertEquals(Event.NONE, c.step(1 * SEC, true, true).event());
        assertEquals(Event.NONE, c.step(239 * SEC, true, true).event());
        assertEquals(new WarmupCountdown.Step(Event.REMINDER, 60), c.step(240 * SEC, true, true));
        assertEquals(Event.NONE, c.step(241 * SEC, true, true).event(), "напоминание один раз");
        assertEquals(new WarmupCountdown.Step(Event.REMINDER, 10), c.step(290 * SEC, true, true));
        assertEquals(Event.NONE, c.step(299 * SEC, true, true).event());
        assertEquals(Event.FINISHED, c.step(300 * SEC, true, true).event());
        assertEquals(Event.NONE, c.step(301 * SEC, true, true).event(), "конец — один раз");
    }

    @Test
    void waitsForBattleStart() {
        var c = new WarmupCountdown();
        assertEquals(Event.NONE, c.step(0, false, true).event());
        assertEquals(Event.STARTED, c.step(90 * SEC, true, true).event());
        assertEquals(Event.NONE, c.step(300 * SEC, true, true).event(), "5 минут — от GO, не от входа шестого");
        assertEquals(Event.REMINDER, c.step(330 * SEC, true, true).event());
    }

    @Test
    void leaverCancelsAndNextCountdownIsFull() {
        var c = new WarmupCountdown();
        assertEquals(Event.NONE, c.step(0, true, false).event());
        c.step(SEC, true, true);
        assertEquals(Event.CANCELLED, c.step(100 * SEC, true, false).event());
        assertEquals(Event.NONE, c.step(101 * SEC, true, false).event());
        assertEquals(new WarmupCountdown.Step(Event.STARTED, 300), c.step(200 * SEC, true, true));
        assertEquals(Event.NONE, c.step(400 * SEC, true, true).event());
    }

    @Test
    void pauseStopsCountdown() {
        var c = new WarmupCountdown();
        assertEquals(Event.STARTED, c.step(0, true, true).event());
        c.step(100 * SEC, true, true);
        // перемирие 2 минуты: отсчёт стоит, напоминаний и конца нет
        for (long t = 101; t <= 220; t++)
            assertEquals(Event.NONE, c.step(t * SEC, true, true, true).event());
        assertEquals(Event.NONE, c.step(300 * SEC, true, true).event(), "5 минут боя ещё не прошли");
        assertEquals(new WarmupCountdown.Step(Event.REMINDER, 60), c.step(360 * SEC, true, true));
        assertEquals(Event.FINISHED, c.step(420 * SEC, true, true).event());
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
