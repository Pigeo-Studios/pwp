package com.pigeostudios.pwp.warfare.hud;

/**
 * Метки в мире (как в Squad). Два вида меток:
 *
 * <ul>
 *   <li><b>приказы</b> лидера отряда/звена (движение, атака, оборона, стройка) и пинг «смотри сюда» — видны и на карте, и
 *       в мире; дальномер (метры) — только у приказа;
 *   <li><b>информационные</b> метки карты (ФОБ, ралли, ПТ, замеченный враг) — только на карте, в мире их нет.
 * </ul>
 *
 * Здесь — что показывать в мире, у чего дальномер, кто видит приказ звена и непрозрачность по дистанции.
 */
public final class WorldMarks {
    private WorldMarks() {}

    public enum Kind {
        /** Приказ своего отряда / звена (движение, атака, оборона, стройка). */
        ORDER,
        /** Пинг лидера «смотри сюда» (короткий, без дальномера). */
        PING,
        /** Метка команды или отряда с карты (ФОБ, ралли, ПТ…). */
        FRIENDLY,
        /** Замеченный враг. */
        ENEMY,
        /** Ворота трассы «Стрельбища» — следующие (или стартовые) для водителя, с дальномером. */
        RANGE_GATE
    }

    /** Рисуется ли метка в мире: только приказы и пинги; информационные — только карта. */
    public static boolean inWorld(Kind k) {
        return k == Kind.ORDER || k == Kind.PING || k == Kind.RANGE_GATE;
    }

    /** Дальномер под значком — только у приказа. */
    public static boolean rangefinder(Kind k) {
        return k == Kind.ORDER || k == Kind.RANGE_GATE;
    }

    /**
     * Кто видит приказ/пинг звена (Bravo/Charlie) в мире: лидер отряда и бойцы этого звена (включая его лидера). Приказ
     * лидера отряда видят все бойцы отряда.
     */
    public static boolean seesFireteamMark(boolean squadLeader, boolean inThatFireteam) {
        return squadLeader || inThatFireteam;
    }

    /** Ставить метки и приказы может только лидер отряда или звена — {@link com.pigeostudios.pwp.warfare.map.MapMarks#canPlace}. */
    public static boolean canPlace(boolean squadLeader, boolean fireteamLeader) {
        return com.pigeostudios.pwp.warfare.map.MapMarks.canPlace(squadLeader, fireteamLeader);
    }

    /** Ближе — значок не рисуется (стоишь на точке). */
    public static final double MIN_DIST = 4;

    /** Дальность показа, блоков. */
    public static double maxDist(Kind k) {
        return switch (k) {
            case ORDER -> 2000;
            case PING -> 600;
            case FRIENDLY -> 600;
            case ENEMY -> 400;
            case RANGE_GATE -> 1500;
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
