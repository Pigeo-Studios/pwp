package com.pigeostudios.pwp.warfare.match;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class PauseSpanTest {
    @Test
    void measuresPause() {
        PauseSpan s = new PauseSpan();
        assertEquals(0, s.end(50)); // без начала — паузы не было
        s.begin(100);
        s.begin(150); // повтор не переносит начало
        assertTrue(s.active());
        assertEquals(200, s.end(300));
        assertFalse(s.active());
        assertEquals(0, s.end(400));
    }

    @Test
    void shiftsOnlyLiveDeadlines() {
        // пауза 1000..1600 (dt = 600), сдвиг в момент 1600
        assertEquals(2600, PauseSpan.shift(2000, 1600, 600)); // ещё не истекла — сдвиг
        assertEquals(1800, PauseSpan.shift(1200, 1600, 600)); // истекла бы на паузе — сдвиг
        assertEquals(900, PauseSpan.shift(900, 1600, 600)); // истекла до паузы — как была
        assertEquals(-1, PauseSpan.shift(-1, 1600, 600)); // не задана
        assertEquals(0, PauseSpan.shift(0, 1600, 600));
        assertEquals(2000, PauseSpan.shift(2000, 1600, 0));
    }

    @Test
    void pauseClockCountsPausedTotal() {
        PauseClock c = new PauseClock();
        c.tick(1000, false);
        c.tick(2000, true);
        c.tick(3000, true);
        c.tick(4000, false);
        assertEquals(2000, c.pausedTotal());
    }
}
