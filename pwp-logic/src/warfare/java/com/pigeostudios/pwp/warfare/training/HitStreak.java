package com.pigeostudios.pwp.warfare.training;

/**
 * Серия попаданий стрелка по мишеням стрельбища — для одной плашки вместо плашки на каждую пулю: очередь из автомата
 * давала десятки «Попадание: N м» подряд (жалоба 09.12). Попадания копятся в серию (пауза дольше {@link #GAP_TICKS} —
 * новая серия), плашка обновляется не чаще {@link #SHOW_EVERY_TICKS}; последнее попадание очереди показывается тиком
 * позже ({@link #due}). Счёт тиков — сервера.
 */
public final class HitStreak {
    /** Пауза между попаданиями дольше — новая серия. */
    public static final long GAP_TICKS = 60;
    /** Плашка обновляется не чаще (0,5 с). */
    public static final long SHOW_EVERY_TICKS = 10;

    private int hits;
    private int damage;
    private int distance;
    private long lastHit = Long.MIN_VALUE / 2;
    private long lastShown = Long.MIN_VALUE / 2;
    private boolean pending;

    /** Попадание: дальность (м) и снятая прочность (0 — ростовая мишень). */
    public void hit(long now, int distance, int damage) {
        if (now - lastHit > GAP_TICKS) {
            hits = 0;
            this.damage = 0;
        }
        hits++;
        this.damage += Math.max(0, damage);
        this.distance = distance;
        lastHit = now;
        pending = true;
    }

    /** Пора показать плашку: есть непоказанное и с прошлой плашки прошло {@link #SHOW_EVERY_TICKS}. */
    public boolean due(long now) {
        return pending && now - lastShown >= SHOW_EVERY_TICKS;
    }

    /** Плашка показана. */
    public void shown(long now) {
        pending = false;
        lastShown = now;
    }

    /** Серия кончилась и всё показано — запись можно забыть. */
    public boolean idle(long now) {
        return !pending && now - lastHit > GAP_TICKS;
    }

    public int hits() {
        return hits;
    }

    public int damage() {
        return damage;
    }

    public int distance() {
        return distance;
    }
}
