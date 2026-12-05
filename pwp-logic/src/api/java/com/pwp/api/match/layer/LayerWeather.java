package com.pwp.api.match.layer;

import java.util.Locale;

/**
 * Погода слоя. Осадки в Minecraft зависят от биома: где холодно — снег, где тепло — дождь, в пустыне — ничего;
 * поэтому {@link #SNOW} — те же осадки, что {@link #RAIN}, и снегом станут только на холодных биомах (на takmachka —
 * дождь; doctor предупреждает). {@link #FOG} — ясно, но видимость ограничена туманом ({@link LayerSky#fogDistance}).
 */
public enum LayerWeather {
    CLEAR(false, false),
    RAIN(true, false),
    /** Гроза: дождь, гром и вспышки молний; молнии безвредны (матч гасит урон и поджог). */
    STORM(true, true),
    FOG(false, false),
    SNOW(true, false);

    private final boolean precipitation;
    private final boolean thunder;

    LayerWeather(boolean precipitation, boolean thunder) {
        this.precipitation = precipitation;
        this.thunder = thunder;
    }

    /** Идут осадки (rain-флаг мира). */
    public boolean precipitation() {
        return precipitation;
    }

    /** Гроза (thunder-флаг мира). */
    public boolean thunder() {
        return thunder;
    }

    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static LayerWeather parse(String s, LayerWeather def) {
        if (s == null || s.isBlank()) return def;
        for (LayerWeather w : values()) if (w.id().equalsIgnoreCase(s.trim())) return w;
        return null;
    }

    public static LayerWeather of(String s) {
        LayerWeather w = parse(s, CLEAR);
        return w == null ? CLEAR : w;
    }
}
