package com.pigeostudios.pwp.warfare.director;

/**
 * Камера «Режиссёра» за летящим: снаряд, ракета, дрон. Без Minecraft — только векторы (оси Minecraft: Y вверх, курс 0 —
 * на +Z, 90 — на −X). Кадр «за снарядом» ({@link #chase}) строится от сглаженного направления полёта, а не от
 * сглаженной позиции: снаряд летит по 15–20 блоков за тик, сглаживание позиции отстало бы на десятки блоков, а так
 * камера держится у снаряда, плавно поворачивая вслед траектории.
 */
public final class ShellCam {
    private static final double EPS = 1.0E-6;

    private ShellCam() {}

    /** Доля сближения за тик для сглаживания с полураспадом {@code halfLifeTicks} тиков (0 и меньше — без сглаживания). */
    public static double alpha(double halfLifeTicks) {
        if (halfLifeTicks <= 0) return 1;
        return 1 - Math.pow(0.5, 1 / halfLifeTicks);
    }

    /** Единичный вектор или null, если вектор почти нулевой. */
    public static double[] unit(double x, double y, double z) {
        double len = Math.sqrt(x * x + y * y + z * z);
        return len < EPS ? null : new double[] {x / len, y / len, z / len};
    }

    /**
     * Шаг сглаженного направления к {@code target} на долю {@code a}; результат единичный. {@code cur} null — сразу
     * {@code target}; {@code target} null (снаряд завис) — прежнее.
     */
    public static double[] smoothDir(double[] cur, double[] target, double a) {
        if (target == null) return cur;
        if (cur == null) return target.clone();
        double[] mixed = unit(
                cur[0] + (target[0] - cur[0]) * a,
                cur[1] + (target[1] - cur[1]) * a,
                cur[2] + (target[2] - cur[2]) * a);
        // ровно назад (разворот на 180) — смесь нулевая: берём цель, иначе камера застрянет
        return mixed == null ? target.clone() : mixed;
    }

    /** Правая сторона по ходу {@code dir} по горизонтали; полёт почти вертикальный — {@code fallback}. */
    public static double[] right(double[] dir, double[] fallback) {
        double[] r = unit(-dir[2], 0, dir[0]);
        return r != null ? r : fallback;
    }

    /**
     * Кадр «за снарядом»: камера сзади по ходу на {@code behind}, выше на {@code up}, сбоку на {@code side} (плюс —
     * вправо по ходу); взгляд — на точку в {@code lead} блоках впереди снаряда.
     *
     * @param dir единичное направление полёта
     * @param right правая сторона по ходу ({@link #right})
     * @return {камера x, y, z, взгляд x, y, z}
     */
    public static double[] chase(
            double px,
            double py,
            double pz,
            double[] dir,
            double[] right,
            double behind,
            double up,
            double side,
            double lead) {
        return new double[] {
            px - dir[0] * behind + right[0] * side,
            py - dir[1] * behind + up,
            pz - dir[2] * behind + right[2] * side,
            px + dir[0] * lead,
            py + dir[1] * lead,
            pz + dir[2] * lead
        };
    }

    /** Поза «из точки смотрю на точку». */
    public static CameraPath.Pose look(double cx, double cy, double cz, double tx, double ty, double tz) {
        return new CameraPath.Pose(
                cx, cy, cz, CameraPath.lookYaw(cx, cz, tx, tz), CameraPath.lookPitch(tx - cx, ty - cy, tz - cz));
    }

    /** Плавные старт и стоп: 0 → 0, 1 → 1, посередине быстрее (smoothstep), вне [0, 1] — край. */
    public static double ease(double k) {
        if (k <= 0) return 0;
        if (k >= 1) return 1;
        return k * k * (3 - 2 * k);
    }

    /**
     * Отъезд после попадания: камера уходит от точки взгляда назад по горизонтали и вверх. Через {@code t} секунд из
     * {@code duration} — доля {@link #ease}; к концу — на {@code back} блоков дальше и {@code rise} выше.
     *
     * @return {x, y, z} камеры
     */
    public static double[] pullback(
            double camX,
            double camY,
            double camZ,
            double lookX,
            double lookZ,
            double t,
            double duration,
            double back,
            double rise) {
        double[] away = unit(camX - lookX, 0, camZ - lookZ);
        if (away == null) away = new double[] {0, 0, 1};
        double s = ease(duration <= 0 ? 1 : t / duration);
        return new double[] {camX + away[0] * back * s, camY + rise * s, camZ + away[2] * back * s};
    }

    /** Курс движения (градусы Minecraft) или NaN, если по горизонтали почти стоит. */
    public static float heading(double vx, double vz) {
        if (vx * vx + vz * vz < 1.0E-8) return Float.NaN;
        return CameraPath.lookYaw(0, 0, vx, vz);
    }

    /**
     * Крен в повороте: поворот вправо (курс растёт) — крен вправо (плюс). {@code gain} градусов крена на градус курса
     * в секунду, не больше {@code max}.
     */
    public static float bank(double yawRateDegPerSec, double gain, double max) {
        return (float) Math.max(-max, Math.min(max, yawRateDegPerSec * gain));
    }

    /**
     * Наклон носа дрона: быстрее и с разгоном — ниже нос (плюс — нос вниз), торможение — нос вверх. Скорость —
     * блоков в секунду, разгон — блоков в секунду за секунду; предел {@code max} градусов.
     */
    public static float noseDown(double speed, double accel, double max) {
        return (float) Math.max(-max, Math.min(max, speed * 0.9 + accel * 1.5));
    }
}
