package com.pwp.core.api;

import io.javalin.http.Context;

/**
 * Разбор параметров запроса — одно место вместо копий {@code Integer.parseInt} по контроллерам: мусор
 * ({@code ?limit=abc}) не даёт 500, число зажимается в границы ({@code page=0} не даёт отрицательный offset,
 * {@code limit=1000000} не выгружает всю таблицу). Тест — {@code ParamsTest}.
 */
public final class Params {
    private Params() {}

    /** Число из строки в границах [min, max]; null/мусор — {@code def}. */
    public static int clampInt(String raw, int def, int min, int max) {
        if (raw == null || raw.isBlank()) return def;
        try {
            long v = Long.parseLong(raw.trim());
            return (int) Math.max(min, Math.min(max, v));
        } catch (NumberFormatException e) {
            return def;
        }
    }

    /** Длинное число из строки; null/пусто/мусор — {@code def}. */
    public static long longOr(String raw, long def) {
        if (raw == null || raw.isBlank()) return def;
        try {
            return Long.parseLong(raw.trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }

    public static int intParam(Context ctx, String name, int def, int min, int max) {
        return clampInt(ctx.queryParam(name), def, min, max);
    }
}
