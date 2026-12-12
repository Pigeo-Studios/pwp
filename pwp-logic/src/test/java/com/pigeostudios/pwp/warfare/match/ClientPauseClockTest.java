package com.pigeostudios.pwp.warfare.match;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ClientPauseClockTest {
    @Test
    void withoutPauseEqualsWallClock() {
        ClientPauseClock c = new ClientPauseClock();
        assertEquals(5000L, c.now(5000L));
    }

    @Test
    void standsStillOnPause() {
        ClientPauseClock c = new ClientPauseClock();
        c.update(true, 1000L);
        assertTrue(c.isPaused());
        assertEquals(1000L, c.now(1000L));
        assertEquals(1000L, c.now(9000L));
    }

    @Test
    void resumesWithoutJump() {
        ClientPauseClock c = new ClientPauseClock();
        c.update(true, 1000L);
        c.update(true, 3000L); // повтор — паузу не сдвигает
        c.update(false, 6000L);
        assertFalse(c.isPaused());
        assertEquals(1000L, c.now(6000L));
        assertEquals(3000L, c.now(8000L));
    }

    @Test
    void resetForgets() {
        ClientPauseClock c = new ClientPauseClock();
        c.update(true, 0L);
        c.update(false, 4000L);
        c.reset();
        assertEquals(10000L, c.now(10000L));
    }
}
