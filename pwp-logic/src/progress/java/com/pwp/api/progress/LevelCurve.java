package com.pwp.api.progress;

/**
 * Кривая уровней (этап 6 беты «Возвращаемость»): со своего уровня N на N + 1 — {@link #cost}(N) = N × 1000 XP. В БД
 * core хранится уровень и XP внутри уровня ({@code player_xp.level}, {@code player_xp.xp}); переполнение переносится
 * на следующий уровень. ОДНА формула: её считает core ({@code XpRepository.addXp}) и показывают клиенты (полоса
 * уровня, «было → стало» на экране итогов).
 *
 * <p>Пакет {@code com.pwp.api.progress} компилируется в pwp-core и в core-service (оба подключают
 * {@code pwp-logic/src/progress/java}) — правила одни и те же на сервере, в core и на экране.
 */
public final class LevelCurve {
    /** XP за уровень: N × {@value} на уровне N. */
    public static final long XP_PER_LEVEL = 1000;

    /** Первый уровень (новый игрок). */
    public static final int FIRST_LEVEL = 1;

    private LevelCurve() {}

    /** XP, нужный с уровня {@code level} до следующего. */
    public static long cost(int level) {
        return Math.max(FIRST_LEVEL, level) * XP_PER_LEVEL;
    }

    /** Уровень и XP внутри него ({@code 0 ≤ xp < cost(level)} после {@link #add}). */
    public record Level(int level, long xp) {
        public Level {
            level = Math.max(FIRST_LEVEL, level);
            xp = Math.max(0, xp);
        }

        public long cost() {
            return LevelCurve.cost(level);
        }

        /** Доля полосы 0..1. */
        public float fraction() {
            return Math.min(1F, (float) xp / cost());
        }

        /** XP до следующего уровня. */
        public long toNext() {
            return Math.max(0, cost() - xp);
        }
    }

    /** Начислить {@code gained} XP: переполнение переносится на следующие уровни (как в core). */
    public static Level add(Level from, long gained) {
        int level = from.level();
        long xp = from.xp() + Math.max(0, gained);
        while (xp >= cost(level)) {
            xp -= cost(level);
            level++;
        }
        return new Level(level, xp);
    }

    /**
     * Обратно: каким был уровень до начисления {@code gained} XP, если после — {@code after}. Ниже первого уровня не
     * уходит (если XP «больше, чем было всего», — первый уровень, 0 XP).
     */
    public static Level subtract(Level after, long gained) {
        int level = after.level();
        long xp = after.xp() - Math.max(0, gained);
        while (xp < 0 && level > FIRST_LEVEL) {
            level--;
            xp += cost(level);
        }
        return new Level(level, Math.max(0, xp));
    }
}
