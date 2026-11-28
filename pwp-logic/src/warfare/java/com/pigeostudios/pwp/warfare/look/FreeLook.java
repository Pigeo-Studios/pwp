package com.pigeostudios.pwp.warfare.look;

/**
 * Свободный обзор (как в Squad, Alt): пока клавиша зажата, мышь крутит только камеру — тело и ствол смотрят, куда
 * смотрели; отпустил — камера плавно возвращается к стволу. Здесь — только математика смещения камеры относительно
 * взгляда игрока (градусы), состояние держит клиент.
 */
public final class FreeLook {
    private FreeLook() {}

    /** Насколько можно отвернуть голову от ствола по горизонтали, градусов. */
    public static final float MAX_YAW = 120F;

    /** Доля смещения, которая остаётся за 1/20 с при возврате (≈0.25 с до почти нуля). */
    public static final float RETURN_KEEP_PER_TICK = 0.45F;

    /** Ниже — смещение считается нулём (возврат закончен). */
    public static final float EPS = 0.05F;

    /** Смещение камеры: горизонталь (yaw) и вертикаль (pitch), градусы. */
    public record Offset(float yaw, float pitch) {
        public static final Offset ZERO = new Offset(0F, 0F);

        public boolean isZero() {
            return Math.abs(yaw) < EPS && Math.abs(pitch) < EPS;
        }
    }

    /**
     * Добавить поворот мыши (уже в градусах, как {@code Entity.turn} ×0.15). Горизонталь — в пределах ±{@link
     * #MAX_YAW}, вертикаль — так, чтобы итоговый наклон камеры ({@code basePitch + pitch}) остался в [-90, 90].
     */
    public static Offset turn(Offset o, float dYaw, float dPitch, float basePitch) {
        float yaw = clamp(o.yaw() + dYaw, -MAX_YAW, MAX_YAW);
        float pitch = clamp(basePitch + o.pitch() + dPitch, -90F, 90F) - basePitch;
        return new Offset(yaw, pitch);
    }

    /** Возврат к стволу за {@code ticks} (дробные — кадры между тиками); ноль — {@link Offset#ZERO}. */
    public static Offset release(Offset o, float ticks) {
        if (ticks <= 0) return o;
        float k = (float) Math.pow(RETURN_KEEP_PER_TICK, ticks);
        Offset next = new Offset(o.yaw() * k, o.pitch() * k);
        return next.isZero() ? Offset.ZERO : next;
    }

    private static float clamp(float v, float lo, float hi) {
        return v < lo ? lo : Math.min(v, hi);
    }
}
