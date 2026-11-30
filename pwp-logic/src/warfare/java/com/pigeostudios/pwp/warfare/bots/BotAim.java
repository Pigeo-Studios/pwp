package com.pigeostudios.pwp.warfare.bots;

/** Углы взгляда болванчика (градусы Minecraft): куда смотреть и как плавно туда повернуть. */
public final class BotAim {
    private BotAim() {}

    /** Разница {@code to - from} кратчайшим путём, −180..180. */
    public static float delta(float from, float to) {
        float d = (to - from) % 360;
        if (d >= 180) d -= 360;
        if (d < -180) d += 360;
        return d;
    }

    /** Повернуть к {@code target} не больше чем на {@code step}. */
    public static float turn(float current, float target, float step) {
        float d = delta(current, target);
        return current + Math.max(-step, Math.min(step, d));
    }

    /** Наклон на цель: вверх — отрицательный, как в игре. */
    public static float pitchTo(double dx, double dy, double dz) {
        return (float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
    }
}
