package com.pigeostudios.pwp.warfare.client;

/**
 * Луч фонаря Open Lights длиннее и сильнее, чем позволяют его конфиги (дальность слоя и {@code maxRange} — до 32
 * блоков). Применяют миксины {@code OpenLightsBeamSpotMixin} (дальность самого источника) и
 * {@code OpenLightsBeamReachMixin} (потолок {@code maxRange} и слои луча в шейдер). Затухание Open Lights —
 * {@code (1 − d/R)^falloff / (1 + 0,06·d²)}: длиннее R — свет дальше не обрывается, сильнее — пятно видно вдали.
 * Тени у Open Lights строятся по сцене в радиусе 32 блоков: дальше луч без теней.
 */
public final class FlashlightReach {
    /** Во сколько раз длиннее луч (24 → 120 блоков); ночь отложена (NightShelf) — как в Open Lights. */
    public static final float RANGE = com.pwp.api.match.layer.NightShelf.SHELVED ? 1F : 5F;
    /** Во сколько раз ярче слои луча (композит Open Lights не даёт пикселю стать ярче его цвета — не слепит). */
    public static final float POWER = com.pwp.api.match.layer.NightShelf.SHELVED ? 1F : 5F;
    /** Потолок дальности источника вместо {@code maxRange} клиента. */
    public static final float MAX = 32F * RANGE;

    /** Какие правки сработали (биты {@link #SPOT}…): миксины с {@code require = 0} молчат, если таргет не нашёлся. */
    private static int applied;

    public static final int SPOT = 1, CAP = 2, LAYER_RANGE = 4, LAYER_POWER = 8;

    private FlashlightReach() {}

    /** Отметка из миксина: правка встала и сработала. */
    public static void mark(int bit) {
        applied |= bit;
    }

    /** Для самопроверки: какие правки луча сработали. */
    public static String status() {
        return "источник " + yes(SPOT) + ", потолок " + yes(CAP) + ", дальность слоёв " + yes(LAYER_RANGE)
                + ", яркость слоёв " + yes(LAYER_POWER);
    }

    private static String yes(int bit) {
        return (applied & bit) != 0 ? "да" : "нет";
    }
}
