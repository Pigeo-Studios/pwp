package com.pigeostudios.pwp.warfare.director;

/**
 * Разгон — ровный ход — торможение (трапеция скорости): сколько пройдено к секунде {@code t}. Плавный старт и стоп
 * камеры и машин без рывка; короткий путь, где на ровный ход места нет, — «треугольник» с той же площадью.
 */
public record MotionProfile(double length, double speed, double ramp) {
    public MotionProfile {
        if (speed <= 0) throw new IllegalArgumentException("скорость ≤ 0");
        length = Math.max(0, length);
        ramp = Math.max(0, Math.min(ramp, length / speed));
    }

    /** Секунд на весь путь. */
    public double duration() {
        return length / speed + ramp;
    }

    /** Пройдено к секунде {@code t} (до старта — 0, после конца — вся длина). */
    public double distanceAt(double t) {
        double total = duration();
        if (t <= 0) return 0;
        if (t >= total) return length;
        if (ramp <= 0) return speed * t;
        if (t < ramp) return speed * t * t / (2 * ramp);
        if (t > total - ramp) {
            double left = total - t;
            return length - speed * left * left / (2 * ramp);
        }
        return speed * (t - ramp / 2);
    }
}
