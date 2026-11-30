package com.pigeostudios.pwp.warfare.observe;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class ShotBookTest {
    private static final UUID A = new UUID(0, 1);

    @Test
    void segmentEndsWhereBulletHitOrWhereItVanished() {
        ShotBook b = new ShotBook();
        b.fired(1, A, 0, 0, 0);
        b.hit(1, 5, 0, 0, true, true);
        ShotBook.Segment s = b.finished(1, 99, 99, 99);
        assertEquals(5.0, s.x1());
        assertTrue(s.hitPlayer());
        assertTrue(s.headshot());
        assertNull(b.finished(1, 0, 0, 0), "второй раз пули уже нет");

        b.fired(2, A, 0, 0, 0);
        ShotBook.Segment miss = b.finished(2, 7, 8, 9);
        assertEquals(9.0, miss.z1());
        assertFalse(miss.hitPlayer());
    }

    @Test
    void piercingBulletCountsOnePlayerHit() {
        ShotBook b = new ShotBook();
        b.fired(1, A, 0, 0, 0);
        b.hit(1, 1, 0, 0, true, false);
        b.hit(1, 2, 0, 0, true, true);
        b.hit(1, 3, 0, 0, false, false);
        assertEquals(1, b.stats(A).hits());
        assertEquals(1, b.stats(A).headshots());
        assertEquals(3.0, b.finished(1, 0, 0, 0).x1());
        assertEquals(100, b.stats(A).accuracy());
    }

    @Test
    void onlyUnusualNumbersAreSuspicious() {
        ShotBook b = new ShotBook();
        for (int i = 0; i < 100; i++) {
            b.fired(i, A, 0, 0, 0);
            if (i % 10 == 0) b.hit(i, 1, 0, 0, true, false);
        }
        assertFalse(b.stats(A).suspicious(), "10% точности — обычно");
        UUID sharp = new UUID(0, 2);
        for (int i = 200; i < 220; i++) {
            b.fired(i, sharp, 0, 0, 0);
            b.hit(i, 1, 0, 0, true, i % 3 != 0);
        }
        assertTrue(b.stats(sharp).suspicious(), "20 попаданий, больше 60% в голову");
    }

    @Test
    void lostBulletsDoNotPileUp() {
        ShotBook b = new ShotBook();
        for (int i = 0; i < ShotBook.LIVE_MAX + 10; i++) b.fired(i, A, 0, 0, 0);
        assertNull(b.finished(0, 0, 0, 0), "самую старую вытеснили");
        assertEquals(ShotBook.LIVE_MAX + 10, b.stats(A).shots());
    }
}
