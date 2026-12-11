package com.pigeostudios.pwp.warfare.match;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class PauseClockTest {
    @Test
    void stopsWhilePaused() {
        PauseClock c = new PauseClock();
        for (long t = 100; t <= 200; t++) c.tick(t, false);
        long died = c.now(200);
        for (long t = 201; t <= 400; t++) c.tick(t, true); // 10 с паузы
        assertEquals(died, c.now(400));
        for (long t = 401; t <= 600; t++) c.tick(t, false);
        assertEquals(died + 200, c.now(600));
    }

    @Test
    void respawnTimerFrozenByPause() {
        PauseClock c = new PauseClock();
        c.tick(1000, false);
        long died = c.now(1000);
        for (long t = 1001; t <= 3000; t++) c.tick(t, true); // 100 с паузы
        assertEquals(9, SpawnRules.respawnSecondsLeft(died, c.now(3000), 10));
    }

    @Test
    void repeatedTickIgnored() {
        PauseClock c = new PauseClock();
        c.tick(10, true);
        c.tick(20, true);
        c.tick(20, true);
        assertEquals(10, c.now(20));
    }
}
