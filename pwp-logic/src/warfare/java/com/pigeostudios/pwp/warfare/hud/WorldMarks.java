package com.pigeostudios.pwp.warfare.hud;

/**
 * Метки в мире (как в Squad): приказ лидера отряда, замеченный враг, запросы — значок над точкой с расстоянием, а не
 * только на карте и компасе. Здесь — какие метки и с какой непрозрачностью показывать по дистанции.
 */
public final class WorldMarks {
    private WorldMarks() {}

    public enum Kind {
        /** Приказ своего отряда / звена (движение, атака, оборона, стройка). */
        ORDER,
        /** Метка команды или отряда с карты (ФОБ, ралли, ПТ…). */
        FRIENDLY,
        /** Замеченный враг. */
        ENEMY
    }

    /** Ближе — значок не рисуется (стоишь на точке). */
    public static final double MIN_DIST = 4;

    /** Дальность показа, блоков. */
    public static double maxDist(Kind k) {
        return switch (k) {
            case ORDER -> 2000;
            case FRIENDLY -> 600;
            case ENEMY -> 400;
        };
    }

    /**
     * Непрозрачность значка 0..1: в пределах дальности — полная, последние 15% дальности — плавно гаснет; ближе
     * {@link #MIN_DIST} и дальше дальности — 0. {@code age} — множитель срока жизни метки (1 — свежая).
     */
    public static float alpha(Kind k, double dist, float age) {
        double max = maxDist(k);
        if (dist < MIN_DIST || dist > max) return 0F;
        double fadeFrom = max * 0.85;
        float a = dist <= fadeFrom ? 1F : (float) ((max - dist) / (max - fadeFrom));
        return Math.max(0F, Math.min(1F, a * Math.max(0F, Math.min(1F, age))));
    }
}
