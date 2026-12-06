package com.pigeostudios.pwp.warfare.map;

/**
 * Числа синхронизации меток карты (игроки и техника): частота, упаковка координат и угла, пороги, сглаживание.
 *
 * <p>Сервер шлёт позиции 5 раз в секунду и только сдвинувшихся ({@link MapPositionBook}); клиент рисует их с
 * отставанием на один интервал, плавно ({@link MapTrack}). Координата — целое в четвертях блока, угол — байт.
 */
public final class MapSync {
    private MapSync() {}

    /** Позиции уходят раз в столько тиков сервера (4 — 5 Гц). */
    public static final int SEND_EVERY_TICKS = 4;

    /** Единиц координаты на блок: четверть блока (на карте это меньше пикселя при любом приближении). */
    public static final int UNITS_PER_BLOCK = 4;

    /** Сдвиг меньше этого (0,5 блока) не шлётся: стоящий не стоит трафика. */
    public static final int MOVE_UNITS = 2;

    /** Поворот меньше этого (3/256 оборота ≈ 4°) не шлётся. */
    public static final int YAW_STEPS = 3;

    /** Длительность перехода к новой точке: чуть больше интервала, чтобы между пакетами метка не замирала. */
    public static final long LERP_NANOS = 230_000_000L;

    /** Скачок дальше этого (респавн, телепорт) — сразу на место, без проезда через полкарты. */
    public static final double SNAP_BLOCKS = 48.0;

    /**
     * Id обезличенных врагов разведки начинаются отсюда (по номеру в списке раскрытых): с id настоящих игроков они не
     * совпадают, иначе по id можно было бы узнать, кто это.
     */
    public static final int ANON_ID_BASE = 1 << 20;

    /** Флаг записи: игрок ранен (лежит). */
    public static final int FLAG_DOWNED = 1;

    public static int unit(double block) {
        return (int) Math.round(block * UNITS_PER_BLOCK);
    }

    public static double block(int unit) {
        return unit / (double) UNITS_PER_BLOCK;
    }

    /** Угол Minecraft (градусы, любые) → байт 0..255. */
    public static int yawByte(float yawDeg) {
        if (!Float.isFinite(yawDeg)) return 0;
        return Math.floorMod(Math.round(yawDeg * 256f / 360f), 256);
    }

    public static float yawDeg(int yawByte) {
        return Math.floorMod(yawByte, 256) * 360f / 256f;
    }

    /** Расстояние между двумя углами-байтами по кратчайшей дуге (0..128). */
    public static int yawDelta(int a, int b) {
        int d = Math.floorMod(a - b, 256);
        return Math.min(d, 256 - d);
    }

    /** Поворот от {@code from} к {@code to} в градусах по кратчайшей дуге (−180..180). */
    public static float shortestTurn(float from, float to) {
        float d = (to - from) % 360f;
        if (d > 180f) d -= 360f;
        if (d < -180f) d += 360f;
        return d;
    }

    public static boolean anonymous(int id) {
        return id >= ANON_ID_BASE;
    }
}
