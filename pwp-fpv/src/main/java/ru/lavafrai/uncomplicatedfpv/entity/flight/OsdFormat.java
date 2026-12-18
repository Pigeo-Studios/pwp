package ru.lavafrai.uncomplicatedfpv.entity.flight;

import java.util.Locale;

/**
 * Числа OSD FPV в духе Betaflight + ELRS (чистая логика, тесты): качество связи → LQ и RSSI в dBm, стрелка «домой»,
 * полётный таймер. Строки — как в прошивке полётного контроллера (латиница, без перевода), это часть картинки.
 */
public final class OsdFormat {
    /** Стрелки «домой» по 45° по часовой: прямо, вправо-вперёд, вправо… */
    private static final String[] ARROWS = {"↑", "↗", "→", "↘", "↓", "↙", "←", "↖"};

    private OsdFormat() {}

    /** RSSI приёмника, dBm: −50 у оператора, около −105 на краю связи. */
    public static int rssiDbm(double quality) {
        return (int) Math.round(-50.0 - (1.0 - clamp(quality, 0.0, 1.0)) * 55.0);
    }

    /** Link Quality ELRS, %: держится 100 почти до края, дальше быстро падает (пакеты теряются). */
    public static int linkQuality(double quality) {
        return (int) Math.round(100.0 * clamp(quality / 0.6, 0.0, 1.0));
    }

    /**
     * Стрелка на оператора относительно носа дрона. Углы — как у сущностей Minecraft (yaw 0 — на +Z, рост — поворот
     * вправо); {@code dx/dz} — от дрона к оператору.
     */
    public static String homeArrow(double droneYawDeg, double dx, double dz) {
        if (dx * dx + dz * dz < 1.0E-6) return ARROWS[0];
        double bearing = Math.toDegrees(Math.atan2(-dx, dz));
        double rel = wrapDegrees(bearing - droneYawDeg);
        int index = Math.floorMod((int) Math.round(rel / 45.0), 8);
        return ARROWS[index];
    }

    /** Полётный таймер «мм:сс» по тикам (20 в секунду), больше часа — минуты растут дальше. */
    public static String timer(long ticks) {
        long seconds = Math.max(0L, ticks) / 20L;
        return String.format(Locale.ROOT, "%02d:%02d", seconds / 60L, seconds % 60L);
    }

    /** Курс 0..359 по yaw сущности (0 — север). */
    public static int heading(double yawDeg) {
        return Math.floorMod((int) Math.round(yawDeg + 180.0), 360);
    }

    /** Подпись деления ленты компаса на кратном 45° курсе или {@code null}. */
    public static String compassLabel(int headingDeg) {
        return switch (Math.floorMod(headingDeg, 360)) {
            case 0 -> "N";
            case 45 -> "NE";
            case 90 -> "E";
            case 135 -> "SE";
            case 180 -> "S";
            case 225 -> "SW";
            case 270 -> "W";
            case 315 -> "NW";
            default -> null;
        };
    }

    /** Угол в (−180; 180]. */
    public static double wrapDegrees(double deg) {
        double d = deg % 360.0;
        if (d > 180.0) d -= 360.0;
        if (d <= -180.0) d += 360.0;
        return d;
    }

    private static double clamp(double v, double lo, double hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }
}
