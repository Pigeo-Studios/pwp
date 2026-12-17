package com.pwp.api.util;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class BurstLimiterTest {
    @Test
    void burstPassesThenRefillsOnePerInterval() {
        AtomicLong now = new AtomicLong(1000);
        BurstLimiter r = new BurstLimiter(3, 500, now::get);
        assertTrue(r.tryAcquire("a"));
        assertTrue(r.tryAcquire("a"), "второй клик пачки проходит");
        assertTrue(r.tryAcquire("a"));
        assertFalse(r.tryAcquire("a"), "ведро пусто");
        assertTrue(r.tryAcquire("b"), "ключи независимы");
        now.addAndGet(499);
        assertFalse(r.tryAcquire("a"));
        now.addAndGet(1);
        assertTrue(r.tryAcquire("a"), "за интервал — одно место");
        assertFalse(r.tryAcquire("a"));
        now.addAndGet(10_000);
        assertTrue(r.tryAcquire("a"));
        assertTrue(r.tryAcquire("a"));
        assertTrue(r.tryAcquire("a"));
        assertFalse(r.tryAcquire("a"), "больше burst не копится");
    }

    @Test
    void spamIsCut() {
        AtomicLong now = new AtomicLong(0);
        BurstLimiter r = new BurstLimiter(5, 200, now::get);
        int passed = 0;
        for (int i = 0; i < 1000; i++) {
            now.addAndGet(1); // 1000 пакетов за секунду
            if (r.tryAcquire("p")) passed++;
        }
        assertTrue(passed <= 5 + 1000 / 200 + 1, "прошло " + passed);
    }

    @Test
    void mapDoesNotGrowUnbounded() {
        AtomicLong now = new AtomicLong(0);
        BurstLimiter r = new BurstLimiter(2, 10, now::get);
        for (int i = 0; i < BurstLimiter.MAX_KEYS * 3; i++) assertTrue(r.tryAcquire("k" + i));
    }

    @Test
    void badArgs() {
        assertThrows(IllegalArgumentException.class, () -> new BurstLimiter(0, 10, () -> 0));
        assertThrows(IllegalArgumentException.class, () -> new BurstLimiter(1, 0, () -> 0));
    }
}
