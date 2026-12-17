package com.pwp.api.util;

import java.util.HashMap;
import java.util.Map;
import java.util.function.LongSupplier;

/**
 * Антиспам клиентских пакетов по ключу (обычно «игрок + тип пакета»): «ведро» на {@code burst} событий, которое
 * наполняется по одному за {@code refillMs}. Короткая очередь законных кликов (выбор варианта → «взять роль»)
 * проходит, поток спама — нет. В отличие от {@link RateLimiter} (раз в интервал) не режет второй пакет пачки.
 * Чистая логика без Forge, потокобезопасен; часы — {@code GameClock::realMillis} на сервере.
 */
public final class BurstLimiter {
    /** При превышении карта чистится от полных вёдер. */
    static final int MAX_KEYS = 4096;

    private final int burst;
    private final long refillMs;
    private final LongSupplier clockMs;
    private final Map<String, Bucket> buckets = new HashMap<>();

    private static final class Bucket {
        double tokens;
        long lastMs;

        Bucket(double tokens, long lastMs) {
            this.tokens = tokens;
            this.lastMs = lastMs;
        }
    }

    public BurstLimiter(int burst, long refillMs, LongSupplier clockMs) {
        if (burst < 1 || refillMs < 1) throw new IllegalArgumentException("burst >= 1, refillMs >= 1");
        this.burst = burst;
        this.refillMs = refillMs;
        this.clockMs = clockMs;
    }

    /** true — событие по ключу принимается (тратит одно место в ведре). */
    public synchronized boolean tryAcquire(String key) {
        long now = clockMs.getAsLong();
        Bucket b = buckets.get(key);
        if (b == null) {
            if (buckets.size() >= MAX_KEYS) prune(now);
            buckets.put(key, new Bucket(burst - 1, now));
            return true;
        }
        refill(b, now);
        if (b.tokens < 1) return false;
        b.tokens -= 1;
        return true;
    }

    private void refill(Bucket b, long now) {
        long dt = now - b.lastMs;
        // часы назад (не должны, но) — просто сдвигаем метку
        if (dt > 0) b.tokens = Math.min(burst, b.tokens + dt / (double) refillMs);
        b.lastMs = now;
    }

    private void prune(long now) {
        buckets.values().removeIf(b -> {
            refill(b, now);
            return b.tokens >= burst;
        });
        if (buckets.size() >= MAX_KEYS) buckets.clear();
    }
}
