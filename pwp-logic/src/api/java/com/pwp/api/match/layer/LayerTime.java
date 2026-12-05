package com.pwp.api.match.layer;

import java.util.Locale;

/**
 * Время суток слоя. {@link #ticks} — {@code dayTime} мира Minecraft (0 — 6:00, 6000 — полдень, 12000 — 18:00, 18000 —
 * полночь). Ночь — полнолуние ({@code dayTime / 24000 % 8 == 0}): луна светит, небо не чёрное.
 */
public enum LayerTime {
    /** Рассвет, ~5:30: солнце у горизонта, длинные тени. */
    DAWN(23_500, false),
    /** День, ~9:00 (утро — солнце не в зените, рельеф читается). */
    DAY(3_000, false),
    /** Закат, ~18:30. */
    DUSK(12_500, false),
    /** Ночь, полночь в полнолуние. */
    NIGHT(18_000, true);

    public final int ticks;
    private final boolean dark;

    LayerTime(int ticks, boolean dark) {
        this.ticks = ticks;
        this.dark = dark;
    }

    /** Тёмное время: ПНВ, ограничение яркости. */
    public boolean dark() {
        return dark;
    }

    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** Разбор id; пусто — {@code def}, неизвестное — null (ошибка формата). */
    public static LayerTime parse(String s, LayerTime def) {
        if (s == null || s.isBlank()) return def;
        for (LayerTime t : values()) if (t.id().equalsIgnoreCase(s.trim())) return t;
        return null;
    }

    /** По id без ошибки: неизвестное — день (клиент со старым/новым сервером). */
    public static LayerTime of(String s) {
        LayerTime t = parse(s, DAY);
        return t == null ? DAY : t;
    }
}
