package com.pigeostudios.pwp.warfare.map;

/**
 * Время жизни маршрутов на карте (как метки в Squad: держатся, пока актуальны, и гаснут). Время — тики мира
 * ({@code level.getGameTime()}) с обеих сторон: раньше сервер ставил время работы сервера, клиент сравнивал его с
 * временем мира — маршрут то не гас никогда, то не появлялся (плейтест 29.11, «пути остаются навсегда»).
 */
public final class PathLife {
    private PathLife() {}

    /** 10 минут. */
    public static final long LIFETIME_TICKS = 12_000L;

    /** Первые 20% жизни — полная яркость, дальше плавное угасание. */
    public static final float HOLD = 0.2F;

    /** Яркость маршрута через {@code elapsed} тиков после создания; 0 — истёк. Отрицательное (часы) — 1. */
    public static float alpha(long elapsed) {
        if (elapsed <= 0) return 1F;
        if (elapsed >= LIFETIME_TICKS) return 0F;
        float t = elapsed / (float) LIFETIME_TICKS;
        if (t < HOLD) return 1F;
        return Math.max(0F, 1F - (float) Math.pow((t - HOLD) / (1F - HOLD), 1.5F));
    }

    public static boolean expired(long createdAt, long now) {
        return createdAt > 0 && now - createdAt >= LIFETIME_TICKS;
    }

    /**
     * Новый маршрут заменяет старый того же автора, типа и отряда (новый приказ — старая линия не висит рядом).
     */
    public static boolean replaces(
            String owner, String type, int squad, String oldOwner, String oldType, int oldSquad) {
        return owner != null
                && !owner.isEmpty()
                && owner.equals(oldOwner)
                && type != null
                && type.equals(oldType)
                && squad == oldSquad;
    }
}
