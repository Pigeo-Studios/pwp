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
    /** Авиаудар: пикирование по направлению захода с высоты не ниже {@link #CAS_MIN_Y} (над домами). */
    public static final int CAS_TICKS = 50;

    public static final double CAS_SPEED_H = 3.5;
    public static final double CAS_START_UP = 45;
    /** Минимальная высота начала захода (мировой Y) — снаряды не цепляют высотки. */
    public static final double CAS_MIN_Y = 262;

    /** Артиллерия от мейна: скорость по горизонтали (блок/тик), пределы времени полёта, высота дуги. */
    public static final double ART_FROM_SPEED = 7.0;

    public static final int ART_MIN_TICKS = 80, ART_MAX_TICKS = 260;
    public static final double ART_APEX_MIN = 120, ART_APEX_MAX = 220;

    /**
     * Безопасная высота старта мины над мейном (мировой Y): ниже — снаряд рождался внутри здания мейна и врезался в
     * крышу (или его стирала защита мейна).
     */
    public static final double ART_SAFE_START_Y = 200;

    /** Дуга из мейна в цель: старт над точкой мейна не ниже {@link #ART_SAFE_START_Y} (вне построек мейна). */
    public static StrikeArc fromMain(double mx, double my, double mz, double tx, double ty, double tz) {
        return from(mx, Math.max(my + 3, ART_SAFE_START_Y), mz, tx, ty, tz);
    }

    /** Высота начала захода авиаудара над целью: не ниже {@link #CAS_MIN_Y}. */
    public static double casStartUp(double targetY) {
        return Math.max(CAS_START_UP, CAS_MIN_Y - targetY);
    }

    /**
     * Дуга из точки старта (мейн) в цель: время полёта по дальности ({@link #ART_FROM_SPEED}, в пределах), высота
     * дуги над верхней из двух точек — от дальности ({@link #ART_APEX_MIN}..{@link #ART_APEX_MAX}).
     */
    public static StrikeArc from(double sx, double sy, double sz, double tx, double ty, double tz) {
        double dist = Math.hypot(tx - sx, tz - sz);
        int t = (int) Math.max(ART_MIN_TICKS, Math.min(ART_MAX_TICKS, Math.round(dist / ART_FROM_SPEED)));
        double apex = Math.max(ART_APEX_MIN, Math.min(ART_APEX_MAX, ART_APEX_MIN + dist / 20.0));
        double top = Math.max(sy, ty) + apex;
        // y(t) = sy + vy0·t − g·t²/2; вершина top в момент τ, приход в ty в момент t: g, vy0 из двух условий
        double a = top - sy, b = top - ty;
        double ra = Math.sqrt(a), rb = Math.sqrt(b);
        double tau = t * ra / (ra + rb);
        double g = 2 * a / (tau * tau);
        double vy0 = g * tau;
        return new StrikeArc(sx, sy, sz, (tx - sx) / t, vy0, (tz - sz) / t, g, t);
    }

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
