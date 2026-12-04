package com.pwp.api.match.layer;

/**
 * Небо матча по слою — общая математика сервера (время мира, погода) и клиента (туман, яркость, ПНВ).
 *
 * <ul>
 *   <li>Время стоит весь матч (как в Squad); слой с {@code cycle} — идёт в {@link #SLOW_CYCLE_DIVISOR} раз медленнее
 *       ванильного: час боя ≈ 3,6 игровых часа, закат успевает стать ночью.
 *   <li>Туман — дальность видимости на клиенте одна для всех ({@code ViewportEvent.RenderFog}); в бою с туманом враг
 *       дальше {@link #fogDistance} не виден ни в прицел, ни без него.
 *   <li>Ночью яркость (gamma) не выше {@link #NIGHT_GAMMA_CAP} — «Ярко» в настройках не превращает ночь в день;
 *       видеть дальше помогает ПНВ ({@link Layer.Nvg}).
 * </ul>
 */
public final class LayerSky {
    /** Медленный цикл: 1 тик игрового времени за столько тиков сервера. */
    public static final int SLOW_CYCLE_DIVISOR = 20;

    /** Длина суток Minecraft в тиках. */
    public static final int DAY_TICKS = 24_000;

    /** Туман погоды «туман», если слой не задал свою дальность. */
    public static final int FOG_DEFAULT = 96;
    /** Гроза: ливень, видно хуже. */
    public static final int STORM_FOG = 192;
    /** Снег: метель. */
    public static final int SNOW_FOG = 160;

    /** Яркость ночью не выше этой (0 — «Мрачно», 0,5 — по умолчанию Minecraft, 1 — «Ярко»). */
    public static final double NIGHT_GAMMA_CAP = 0.5;

    /** Туман начинается с этой доли дальности (мягкий край, а не стена). */
    public static final float FOG_NEAR_FRACTION = 0.15f;

    private LayerSky() {}

    /**
     * {@code dayTime} мира через {@code elapsedTicks} тиков матча. Без цикла — время слоя; с циклом — сдвиг на
     * {@code elapsed / SLOW_CYCLE_DIVISOR}. Сутки — первые (полнолуние), число не уходит за {@link #DAY_TICKS}·8.
     */
    public static long dayTime(LayerTime time, boolean cycle, long elapsedTicks) {
        long t = time.ticks;
        if (cycle && elapsedTicks > 0) t += elapsedTicks / SLOW_CYCLE_DIVISOR;
        return Math.floorMod(t, (long) DAY_TICKS * 8);
    }

    /** Дальность тумана: явная у слоя (в рамках {@link Layer#MIN_FOG}…{@link Layer#MAX_FOG}) или по погоде; 0 — нет. */
    public static int fogDistance(LayerWeather weather, int fog) {
        if (fog > 0) return Math.max(Layer.MIN_FOG, Math.min(Layer.MAX_FOG, fog));
        if (weather == null) return 0;
        return switch (weather) {
            case FOG -> FOG_DEFAULT;
            case STORM -> STORM_FOG;
            case SNOW -> SNOW_FOG;
            default -> 0;
        };
    }

    /** Дальняя граница тумана кадра: не дальше тумана слоя (0 — как у Minecraft). */
    public static float farPlane(float vanillaFar, int layerFog) {
        if (layerFog <= 0) return vanillaFar;
        return Math.min(vanillaFar, layerFog);
    }

    /** Ближняя граница тумана кадра при дальней {@code far}. */
    public static float nearPlane(float vanillaNear, float far, int layerFog) {
        if (layerFog <= 0) return vanillaNear;
        return Math.min(vanillaNear, far * FOG_NEAR_FRACTION);
    }

    /** Предел яркости: ночью {@link #NIGHT_GAMMA_CAP}, иначе без предела (NaN). */
    public static double gammaCap(LayerTime time) {
        return time != null && time.dark() ? NIGHT_GAMMA_CAP : Double.NaN;
    }

    /** Яркость кадра с учётом предела слоя. */
    public static double gamma(double playerGamma, LayerTime time) {
        double cap = gammaCap(time);
        return Double.isNaN(cap) ? playerGamma : Math.min(playerGamma, cap);
    }

    /** Может ли боец включить ПНВ: тёмный слой, ПНВ у всех или боец — лидер (командир, SL, FTL). */
    public static boolean nvgAllowed(LayerTime time, Layer.Nvg nvg, boolean leader) {
        if (time == null || !time.dark() || nvg == null) return false;
        return switch (nvg) {
            case ALL -> true;
            case LEADERS -> leader;
            case NONE -> false;
        };
    }
}
