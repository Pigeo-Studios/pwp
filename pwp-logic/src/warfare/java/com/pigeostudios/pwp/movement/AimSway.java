package com.pigeostudios.pwp.movement;

/**
 * Раскачка прицела — одна кривая для всех источников (выносливость, подавление, ранение). Время — в тиках с дробной
 * частью кадра, поэтому клиент применяет смещение каждый кадр, а не ступенькой раз в тик (ступеньки 20 Гц в прицеле
 * выглядели дёрганьем). Смещение двигает настоящий взгляд: TaCZ стреляет по повороту игрока на сервере, и пуля
 * летит туда же, куда смотрит прицел. Скорость кривой ограничена ({@link #maxRateDegPerTick}): сервер знает
 * поворот с опозданием до тика, быстрая тряска уводила бы пулю от точки прицела.
 */
public final class AimSway {
    /** Ранение: ХП ≤ {@link #WOUND_HP} — лёгкая раскачка, ≤ {@link #BADLY_WOUNDED_HP} — сильнее. */
    public static final float WOUND_HP = 10F;

    public static final float BADLY_WOUNDED_HP = 6F;
    public static final float WOUND_SWAY_DEG = 0.35F;
    public static final float BADLY_WOUNDED_SWAY_DEG = 0.9F;

    // частоты, рад/тик: выносливость — медленное «дыхание», подавление — быстрее, ранение — медленный увод
    static final double STAMINA_YAW_W = 0.13, STAMINA_PITCH_W = 0.21;
    static final double SUPP_YAW_W = 0.45, SUPP_PITCH_W = 0.65;
    static final double WOUND_YAW_W = 0.05, WOUND_PITCH_W = 0.08;

    private AimSway() {}

    /** Амплитуда раскачки от ранения, градусы. */
    public static float woundAmp(float hp) {
        if (hp <= 0F) return 0F;
        if (hp <= BADLY_WOUNDED_HP) return BADLY_WOUNDED_SWAY_DEG;
        if (hp <= WOUND_HP) return WOUND_SWAY_DEG;
        return 0F;
    }

    /** Смещение взгляда {yaw, pitch} в градусах в момент {@code t} (тики, с дробью кадра). */
    public static float[] offset(double t, float staminaAmp, float suppressionAmp, float woundAmp) {
        double yaw = staminaAmp * Math.sin(t * STAMINA_YAW_W) * 0.8
                + suppressionAmp * Math.sin(t * SUPP_YAW_W) * 0.6
                + woundAmp * Math.sin(t * WOUND_YAW_W);
        double pitch = staminaAmp * Math.sin(t * STAMINA_PITCH_W + 1.0) * 0.5
                + suppressionAmp * Math.sin(t * SUPP_PITCH_W + 0.5) * 0.4
                + woundAmp * Math.cos(t * WOUND_PITCH_W) * 0.6;
        return new float[] {(float) yaw, (float) pitch};
    }

    /** Верхняя граница скорости смещения, градусы за тик, при максимальных амплитудах всех источников. */
    public static double maxRateDegPerTick() {
        double yaw = Stamina.MAX_SWAY_DEG * 0.8 * STAMINA_YAW_W
                + Suppression.MAX_SWAY_DEG * 0.6 * SUPP_YAW_W
                + BADLY_WOUNDED_SWAY_DEG * WOUND_YAW_W;
        double pitch = Stamina.MAX_SWAY_DEG * 0.5 * STAMINA_PITCH_W
                + Suppression.MAX_SWAY_DEG * 0.4 * SUPP_PITCH_W
                + BADLY_WOUNDED_SWAY_DEG * 0.6 * WOUND_PITCH_W;
        return Math.max(yaw, pitch);
    }
}
