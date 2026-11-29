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
     * Направление камеры в обзоре — абсолютные углы, а не «взгляд игрока + смещение». Иначе мод, который тянет тело за
     * камерой (бег ParCool, техника), даёт петлю: камера = тело + смещение → тело догоняет → камера уходит дальше, и
     * обзор «разгоняется» без мыши (жалоба плейтеста 29.11, бег с Ctrl).
     */
    public record View(float yaw, float pitch) {}

    /**
     * Поворот мыши в обзоре: горизонталь — в пределах ±{@link #MAX_YAW} от тела ({@code bodyYaw}), вертикаль — [-90,
     * 90].
     */
    public static View turn(View v, float dYaw, float dPitch, float bodyYaw) {
        float rel = clamp(wrap(v.yaw() + dYaw - bodyYaw), -MAX_YAW, MAX_YAW);
        return new View(bodyYaw + rel, clamp(v.pitch() + dPitch, -90F, 90F));
    }

    /** Камера относительно тела — для плавного возврата {@link #release} после отпускания клавиши. */
    public static Offset offsetOf(View v, float bodyYaw, float bodyPitch) {
        return new Offset(wrap(v.yaw() - bodyYaw), v.pitch() - bodyPitch);
    }

    /** Угол в (-180, 180]. */
    public static float wrap(float deg) {
        float d = deg % 360F;
        if (d > 180F) d -= 360F;
        if (d <= -180F) d += 360F;
        return d;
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
