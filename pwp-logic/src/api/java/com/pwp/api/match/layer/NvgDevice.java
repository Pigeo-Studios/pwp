package com.pwp.api.match.layer;

import java.util.Locale;

/**
 * Модель прибора ночного видения — как выглядит ПНВ игрока. Право включить решает слой ({@link LayerSky#nvgAllowed}),
 * а картинку — прибор: без ПНВ-шлема у всех одинаковый монокуляр, шлемы WRB-Armor — свои приборы (число труб, фосфор,
 * усиление, дальность, шум). Числа уходят uniform'ами в шейдер {@code pwpwarfare:nvg}.
 *
 * <p>Шторка и прогрев ({@link #slide}, {@link #power}): очки опускаются {@value #FLIP_MS} мс, трубка разгорается
 * {@value #WARM_MS} мс; поднятые — уезжают вверх за {@value #RAISE_MS} мс.
 */
public enum NvgDevice {
    /** Без ПНВ-шлема: монокуляр (PVS-14 / 1ПН138) — одна зелёная труба, по краям видно ночь вторым глазом. */
    MONO(1, 0F, 14F, 96F, 1.0F, 0.47F, 0.80F, 0.7F),
    /** ПНВ-10Т «Ратника»: бинокуляр, зелёный фосфор, трубка попроще — шумнее и тусклее. */
    PNV10T(2, 0F, 12F, 96F, 1.25F, 0.44F, 0.92F, 1.1F),
    /** FC-B2200: бинокуляр, трубка лучше — зелёно-белый фосфор, дальше и чище. */
    FCB2200(2, 0.45F, 15F, 112F, 0.85F, 0.45F, 0.92F, 0.5F),
    /** GPNVG-18: четыре трубы панорамой (боковые меньше), белый фосфор, лучшая трубка. */
    GPNVG(4, 1F, 17F, 128F, 0.70F, 0.42F, 0.97F, 0.3F);

    /** Очки опускаются, мс. */
    public static final long FLIP_MS = 350;
    /** Трубка разгорается после того, как очки почти опустились, мс. */
    public static final long WARM_MS = 450;
    /** Поднятые очки уезжают вверх, мс. */
    public static final long RAISE_MS = 300;

    /** Труб: 1 — монокуляр, 2 — бинокуляр, 4 — панорама. */
    public final int tubes;
    /** Фосфор: 0 — зелёный, 1 — белый. */
    public final float phosphor;
    /** Усиление яркости сцены (до мягкого потолка). */
    public final float gain;
    /** Дальность прибора в ясную погоду, блоки: дальше картинка тает в шум. */
    public final float range;
    /** Множитель зерна трубки. */
    public final float noise;
    /** Радиус трубы в долях высоты экрана. */
    public final float tubeRadius;
    /** Насколько корпус закрывает обзор вокруг труб (0 — не закрывает, 1 — чёрное). */
    public final float cover;
    /**
     * Мыльность оптики, пиксели размытия на 1080p: трубка попроще — мягче картинка (как разные приборы MW 2019).
     * Вблизи (1–4 блока) шейдер добавляет расфокус: прибор сфокусирован на даль.
     */
    public final float soft;

    NvgDevice(
            int tubes,
            float phosphor,
            float gain,
            float range,
            float noise,
            float tubeRadius,
            float cover,
            float soft) {
        this.tubes = tubes;
        this.phosphor = phosphor;
        this.gain = gain;
        this.range = range;
        this.noise = noise;
        this.tubeRadius = tubeRadius;
        this.cover = cover;
        this.soft = soft;
    }

    /**
     * Прибор по id шлема на голове ({@code warbornrenewed:gpngv-nato-wood}…); null/пусто/обычный шлем — монокуляр.
     * Новый ПНВ-шлем без своего профиля — тоже монокуляр.
     */
    public static NvgDevice forHelmet(String itemId) {
        if (itemId == null || itemId.isBlank()) return MONO;
        String id = itemId.toLowerCase(Locale.ROOT);
        if (id.contains("gpngv") || id.contains("gpnvg")) return GPNVG;
        if (id.contains("ratnik-10t") || id.contains("pnv10t")) return PNV10T;
        if (id.contains("fc-b2200")) return FCB2200;
        return MONO;
    }

    /** Дальность с погодой: дождь, снег и гроза гасят картинку раньше (на треть). */
    public float range(LayerWeather weather) {
        return weather != null && weather.precipitation() ? range * 2F / 3F : range;
    }

    /**
     * Положение очков: 1 — опущены перед глазами, 0 — подняты (вне экрана).
     *
     * @param on ПНВ включён
     * @param ms сколько прошло с переключения
     */
    public static float slide(boolean on, long ms) {
        return on ? smooth(ms / (float) FLIP_MS) : 1F - smooth(ms / (float) RAISE_MS);
    }

    /** Яркость трубки 0..1: разгорается к концу шторки, гаснет сразу при подъёме. */
    public static float power(boolean on, long ms) {
        if (!on) return 1F - smooth(ms / (float) (RAISE_MS / 2));
        return smooth((ms - FLIP_MS * 0.6F) / WARM_MS);
    }

    /** Рисовать ли прибор: включён или ещё уезжает вверх после выключения. */
    public static boolean visible(boolean on, long ms) {
        return on || ms < RAISE_MS;
    }

    private static float smooth(float t) {
        float x = Math.max(0F, Math.min(1F, t));
        return x * x * (3F - 2F * x);
    }
}
