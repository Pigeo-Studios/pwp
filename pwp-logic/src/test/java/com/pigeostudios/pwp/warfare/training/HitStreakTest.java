package com.pigeostudios.pwp.warfare.training;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class HitStreakTest {
    @Test
    void firstHitShownAtOnce() {
        HitStreak s = new HitStreak();
        s.hit(100, 50, 0);
        assertTrue(s.due(100));
        assertEquals(1, s.hits());
    }

    @Test
    void burstIsOnePlateWithCount() {
        HitStreak s = new HitStreak();
        int plates = 0;
        // очередь: 20 пуль за 2 с (по попаданию раз в 2 тика)
        for (long t = 0; t < 40; t++) {
            if (t % 2 == 0) s.hit(t, 100, 0);
            if (s.due(t)) {
                s.shown(t);
                plates++;
            }
        }
        // хвост очереди — догоняющая плашка
        for (long t = 40; t < 60; t++)
            if (s.due(t)) {
                s.shown(t);
                plates++;
            }
        assertEquals(20, s.hits());
        assertTrue(plates <= 5, "плашек не больше раза в 0,5 с, было " + plates);
        assertFalse(s.due(60), "всё показано");
    }

    @Test
    void pauseStartsNewStreak() {
        HitStreak s = new HitStreak();
        s.hit(0, 100, 30);
        s.hit(5, 100, 20);
        assertEquals(2, s.hits());
        assertEquals(50, s.damage());
        s.shown(5);
        assertFalse(s.idle(5 + HitStreak.GAP_TICKS));
        assertTrue(s.idle(6 + HitStreak.GAP_TICKS));
        s.hit(5 + HitStreak.GAP_TICKS + 1, 150, 10);
        assertEquals(1, s.hits());
        assertEquals(10, s.damage());
        assertEquals(150, s.distance());
    }
}
