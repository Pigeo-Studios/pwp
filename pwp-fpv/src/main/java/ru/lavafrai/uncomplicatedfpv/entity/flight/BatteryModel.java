package ru.lavafrai.uncomplicatedfpv.entity.flight;

/**
 * Телеметрия батареи для OSD (чистая логика): напряжение 4S LiPo по заряду SBW, ток по тяге, расход за полёт.
 * В оригинале на OSD были постоянные строки «15,6 В / 4,6 А / 0,04 А·ч».
 */
public final class BatteryModel {
    /** 4S LiPo: 4,2 В на банку полная, ~3,3 В — «пустая» под нагрузкой. */
    private static final double FULL_VOLTS = 16.8;

    private static final double EMPTY_VOLTS = 13.2;

    /** Порог «НИЗКИЙ ЗАРЯД» по доле энергии. */
    public static final double LOW_FRACTION = 0.2;

    private BatteryModel() {}

    /**
     * Напряжение под нагрузкой. Кривая LiPo: быстрая просадка в начале и в конце, ровное плато посередине; под тягой
     * напряжение проседает (до ~0,6 В на полном газу).
     */
    public static double volts(double energyFraction, double throttle) {
        double f = clamp(energyFraction, 0.0, 1.0);
        double plateau = EMPTY_VOLTS + (FULL_VOLTS - EMPTY_VOLTS) * (0.15 + 0.7 * f);
        double top = f > 0.9 ? (f - 0.9) / 0.1 * 0.15 * (FULL_VOLTS - EMPTY_VOLTS) : 0.0;
        double knee = f < 0.15 ? (0.15 - f) / 0.15 * 0.15 * (FULL_VOLTS - EMPTY_VOLTS) : 0.0;
        double sag = 0.6 * clamp(throttle, 0.0, 1.0);
        return clamp(plateau + top - knee - sag, EMPTY_VOLTS - 0.6, FULL_VOLTS);
    }

    /** Ток, А: висение ~3 А, полный газ ~45 А (тяга SBW 0..0,2 — растягиваем на 0..1). */
    public static double amps(double sbwPower, double speedBlocksPerTick) {
        double throttle = clamp(Math.abs(sbwPower) / 0.2, 0.0, 1.0);
        double cruise = clamp(speedBlocksPerTick / 2.0, 0.0, 1.0);
        return 3.0 + 38.0 * throttle + 4.0 * cruise;
    }

    /** Газ 0..1 по тяге SBW. */
    public static double throttle(double sbwPower) {
        return clamp(Math.abs(sbwPower) / 0.2, 0.0, 1.0);
    }

    /** Ампер-часы за один тик при токе {@code amps} (тик = 1/20 с). */
    public static double ampHoursPerTick(double amps) {
        return amps / 20.0 / 3600.0;
    }

    private static double clamp(double v, double lo, double hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }
}
