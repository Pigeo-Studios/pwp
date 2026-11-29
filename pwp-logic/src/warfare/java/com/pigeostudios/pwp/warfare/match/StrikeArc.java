package com.pigeostudios.pwp.warfare.match;

/**
 * Траектория снаряда удара командира (как в Squad: прилёт виден и слышен). Снаряд летит из стороны источника
 * (артиллерия — от своего мейна, авиаудар — по направлению захода) и за {@code ticks} тиков приходит ровно в цель:
 * по горизонтали равномерно, по вертикали — парабола с ускорением {@code gravity} (0 — прямой пикирующий заход
 * ракет). Сервер ведёт снаряд по этой кривой и отпускает перед целью, чтобы он сам врезался и взорвался.
 *
 * @param sx старт X
 * @param sy старт Y
 * @param sz старт Z
 * @param vx скорость X (блок/тик)
 * @param vy0 начальная вертикальная скорость
 * @param vz скорость Z
 * @param gravity ускорение вниз (блок/тик²)
 * @param ticks время полёта до цели
 */
public record StrikeArc(double sx, double sy, double sz, double vx, double vy0, double vz, double gravity, int ticks) {

    /** Артиллерия: из стороны мейна, высокая дуга. */
    public static final int ART_TICKS = 100;

    public static final double ART_SPEED_H = 1.6;
    public static final double ART_START_UP = 20;
    public static final double ART_GRAVITY = 0.05;
    /** Ракеты авиаудара: пологое пикирование по направлению захода. */
    public static final int CAS_TICKS = 40;

    public static final double CAS_SPEED_H = 2.5;
    public static final double CAS_START_UP = 45;

    /**
     * @param tx цель X
     * @param ty цель Y (поверхность)
     * @param tz цель Z
     * @param dirX направление полёта (откуда → куда), X; нормируется; нулевое — с севера
     * @param dirZ направление полёта, Z
     */
    public static StrikeArc plan(
            double tx,
            double ty,
            double tz,
            double dirX,
            double dirZ,
            double speedH,
            double startUp,
            double gravity,
            int ticks) {
        double len = Math.hypot(dirX, dirZ);
        if (len < 1e-6) {
            dirX = 0;
            dirZ = 1;
            len = 1;
        }
        dirX /= len;
        dirZ /= len;
        int t = Math.max(1, ticks);
        double d = speedH * t;
        double sx = tx - dirX * d, sz = tz - dirZ * d, sy = ty + startUp;
        double vy0 = (ty - sy + 0.5 * gravity * t * t) / t;
        return new StrikeArc(sx, sy, sz, dirX * speedH, vy0, dirZ * speedH, gravity, t);
    }

    public double x(double t) {
        return sx + vx * t;
    }

    public double y(double t) {
        return sy + vy0 * t - 0.5 * gravity * t * t;
    }

    public double z(double t) {
        return sz + vz * t;
    }

    public double vy(double t) {
        return vy0 - gravity * t;
    }

    /** Наивысшая точка над стартом (для проверки «видно дугу»). */
    public double apexAboveStart() {
        if (gravity <= 0 || vy0 <= 0) return 0;
        return vy0 * vy0 / (2 * gravity);
    }

    /** Азимут (0 — север, по часовой) → единичный вектор направления полёта по X/Z (север — −Z). */
    public static double[] dirOfAzimuth(double azimuthDeg) {
        double r = Math.toRadians(azimuthDeg);
        return new double[] {Math.sin(r), -Math.cos(r)};
    }
}
