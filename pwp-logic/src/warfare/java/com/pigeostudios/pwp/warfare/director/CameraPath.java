package com.pigeostudios.pwp.warfare.director;

import java.util.ArrayList;
import java.util.List;

/**
 * Пролёт камеры по ключевым точкам: положение — по {@link SplinePath} с постоянной скоростью и плавным стартом/стопом
 * ({@link MotionProfile}), повороты — тем же сплайном по «развёрнутым» углам (поворот кратчайшим путём, без кувырка на
 * переходе 180/−180). Орбита — {@link #orbit}.
 */
public final class CameraPath {
    /** Ключевая точка: где камера и куда смотрит (градусы Minecraft). */
    public record Key(double x, double y, double z, float yaw, float pitch) {}

    /** Кадр камеры. */
    public record Pose(double x, double y, double z, float yaw, float pitch) {}

    private final SplinePath path;
    private final SplinePath angles;
    private final MotionProfile profile;

    /**
     * @param speed блоков в секунду
     * @param ramp секунд разгона и торможения
     */
    public CameraPath(List<Key> keys, double speed, double ramp) {
        if (keys.isEmpty()) throw new IllegalArgumentException("нет ключевых точек");
        List<double[]> pos = new ArrayList<>();
        List<double[]> rot = new ArrayList<>();
        double yaw = keys.get(0).yaw();
        for (int i = 0; i < keys.size(); i++) {
            Key k = keys.get(i);
            if (i > 0) yaw += delta((float) yaw, k.yaw());
            pos.add(new double[] {k.x(), k.y(), k.z()});
            rot.add(new double[] {yaw, k.pitch(), 0});
        }
        path = new SplinePath(pos);
        angles = new SplinePath(rot);
        profile = new MotionProfile(path.length(), speed, ramp);
    }

    public double duration() {
        return profile.duration();
    }

    public double length() {
        return path.length();
    }

    /** Кадр на секунде {@code t} от старта пролёта. */
    public Pose at(double t) {
        double d = profile.distanceAt(t);
        double[] p = path.at(Math.min(d, path.length()));
        double[] r = anglesAt(path.param(d));
        return new Pose(p[0], p[1], p[2], (float) r[0], (float) Math.max(-90, Math.min(90, r[1])));
    }

    /** Углы на параметре {@code u} (номер отрезка + доля) — сплайн тех же точек по углам. */
    private double[] anglesAt(double u) {
        return angles.atParam(u);
    }

    /**
     * Орбита: камера по кругу вокруг цели, взгляд на неё.
     *
     * @param degreesPerSecond скорость облёта (знак — направление)
     * @param startDegrees откуда начать (угол Minecraft от цели к камере)
     */
    public static Pose orbit(
            double cx,
            double cy,
            double cz,
            double radius,
            double height,
            double degreesPerSecond,
            double startDegrees,
            double t) {
        double a = Math.toRadians(startDegrees + degreesPerSecond * t);
        double x = cx - Math.sin(a) * radius;
        double z = cz + Math.cos(a) * radius;
        double y = cy + height;
        return new Pose(x, y, z, lookYaw(x, z, cx, cz), lookPitch(cx - x, cy - y, cz - z));
    }

    /** Поворот «смотреть из (x,z) на (tx,tz)» в градусах Minecraft (0 — +Z, 90 — −X). */
    public static float lookYaw(double x, double z, double tx, double tz) {
        return (float) Math.toDegrees(Math.atan2(-(tx - x), tz - z));
    }

    /** Наклон на цель: вверх — отрицательный. */
    public static float lookPitch(double dx, double dy, double dz) {
        return (float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
    }

    public static float delta(float from, float to) {
        float d = (to - from) % 360;
        if (d >= 180) d -= 360;
        if (d < -180) d += 360;
        return d;
    }
}
