package com.pigeostudios.pwp.warfare.map;

/**
 * Плавная метка карты на клиенте: новая точка от сервера — не прыжок, а проезд от того места, где метка нарисована
 * сейчас, за {@link MapSync#LERP_NANOS}. Пакеты идут чаще, чем длится проезд, поэтому идущий игрок едет без остановок
 * с отставанием примерно в один интервал. Скачок дальше {@link MapSync#SNAP_BLOCKS} и первая точка — сразу на место.
 * Угол поворачивается по кратчайшей дуге.
 */
public final class MapTrack {
    private double fromX, fromZ, toX, toZ;
    private float fromYaw, toYaw;
    private long start;
    private boolean ready;

    /** Новая точка от сервера (время — {@code System.nanoTime()}). */
    public void target(double x, double z, float yaw, long now) {
        if (!ready || Math.hypot(x - x(now), z - z(now)) > MapSync.SNAP_BLOCKS) {
            snap(x, z, yaw, now);
            return;
        }
        double cx = x(now), cz = z(now);
        float cy = yaw(now);
        fromX = cx;
        fromZ = cz;
        fromYaw = cy;
        toX = x;
        toZ = z;
        toYaw = cy + MapSync.shortestTurn(cy, yaw);
        start = now;
    }

    /** Сразу на место, без проезда. */
    public void snap(double x, double z, float yaw, long now) {
        fromX = toX = x;
        fromZ = toZ = z;
        fromYaw = toYaw = yaw;
        start = now;
        ready = true;
    }

    public boolean ready() {
        return ready;
    }

    private double t(long now) {
        double t = (now - start) / (double) MapSync.LERP_NANOS;
        return t <= 0 ? 0 : t >= 1 ? 1 : t;
    }

    public double x(long now) {
        return fromX + (toX - fromX) * t(now);
    }

    public double z(long now) {
        return fromZ + (toZ - fromZ) * t(now);
    }

    public float yaw(long now) {
        return (float) (fromYaw + (toYaw - fromYaw) * t(now));
    }
}
