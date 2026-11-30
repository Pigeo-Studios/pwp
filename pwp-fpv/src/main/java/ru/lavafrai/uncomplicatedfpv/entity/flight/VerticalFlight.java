package ru.lavafrai.uncomplicatedfpv.entity.flight;

/**
 * Вертикальное движение дрона поверх физики SBW (чистая логика, без Minecraft).
 *
 * <p>SBW ставит вертикальную скорость {@code 0.05 × тики удержания} без верхней границы: за 3 с подъём доходит до
 * ~3 блоков/тик (≈216 км/ч), а отпустил кнопку — дрон встаёт как вкопанный. Здесь: потолок скорости подъёма/спуска,
 * ограничение ускорения (инерция в обе стороны) и «эффект земли» — у самой земли спуск мягко замедляется.</p>
 *
 * <p>Скорости — блоки за тик (1 б/т = 20 м/с = 72 км/ч).</p>
 */
public final class VerticalFlight {

    /** Параметры одного типа дрона. */
    public record Tuning(
            double maxClimb,
            double maxDescent,
            double accel,
            double brake,
            double groundEffectHeight,
            double touchdownSpeed) {

        /** FPV-квадрик: резкий, ~12 м/с вверх, ~10 м/с вниз. */
        public static final Tuning FPV = new Tuning(0.60, 0.50, 0.060, 0.090, 3.0, 0.12);

        /** Mavic: плавный, как DJI — ~6 м/с вверх, ~5 м/с вниз. */
        public static final Tuning MAVIC = new Tuning(0.30, 0.25, 0.030, 0.050, 4.0, 0.08);
    }

    private VerticalFlight() {}

    /**
     * Вертикальная скорость на этот тик.
     *
     * @param previous скорость прошлого тика (после столкновений — у земли/потолка уже 0)
     * @param desired что насчитала физика SBW на этот тик
     * @param heightAboveGround высота над опорой, блоки ({@code Double.POSITIVE_INFINITY} — далеко)
     */
    public static double next(double previous, double desired, double heightAboveGround, Tuning t) {
        double target = clamp(desired, -t.maxDescent, t.maxClimb);
        // Эффект земли: в нижних groundEffectHeight блоках потолок спуска плавно падает до скорости касания.
        if (target < 0.0 && heightAboveGround < t.groundEffectHeight) {
            double k = clamp(heightAboveGround / t.groundEffectHeight, 0.0, 1.0);
            double limit = t.touchdownSpeed + (t.maxDescent - t.touchdownSpeed) * k;
            target = Math.max(target, -limit);
        }
        // Разгон — accel, торможение (к нулю или разворот) — brake: остановка быстрее разгона, но не мгновенная.
        double delta = target - previous;
        boolean braking = previous != 0.0
                && (Math.abs(target) < Math.abs(previous) || Math.signum(target) * Math.signum(previous) < 0);
        double step = braking ? t.brake : t.accel;
        return previous + clamp(delta, -step, step);
    }

    private static double clamp(double v, double lo, double hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }
}
