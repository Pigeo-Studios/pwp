package com.pwp.api.cosmetics;

/**
 * Визуалы основателя («демон»): кто их носит, перелив ника в Tab, поза крыльев. Носит только владелец сервера
 * (OWNER) в креативе — сыграть «как все» можно, просто выйдя из креатива; боты — никогда. Сервер решает, у кого
 * они горят, клиенты только рисуют.
 *
 * <p>Поза крыльев — по мотивам анимации драконьих крыльев мода Icarus (Cammie, модель cybercat5555): на земле
 * сложены и чуть «дышат», присел — прижаты, в воздухе — раскрыты и машут, быстрее, если летит вперёд.
 */
public final class FounderFx {
    private FounderFx() {}

    /** Горят ли визуалы у игрока. */
    public static boolean active(boolean owner, boolean creative, boolean bot) {
        return owner && creative && !bot;
    }

    // --- ник: перелив адского огня --------------------------------------------------------------------

    private static final int EMBER = 0x6E0606;
    private static final int BLOOD = 0xD8180E;
    private static final int FLARE = 0xFFB040;

    /** Длина волны блика в символах и шаг его движения. */
    private static final int SWEEP = 22;

    private static final long STEP_MS = 65;

    /**
     * Цвет символа {@code index} ника в момент {@code timeMs} (0xRRGGBB): медленная волна тлеющий уголь ↔ кровь
     * и бегущий по нику огненный блик.
     */
    public static int shimmer(int index, long timeMs) {
        double base = 0.5 + 0.5 * Math.sin(index * 0.55 - timeMs / 380.0);
        int c = lerp(EMBER, BLOOD, (float) base);
        double pos = Math.floorMod(timeMs / STEP_MS - index, SWEEP);
        double dist = Math.min(pos, SWEEP - pos);
        float flare = (float) Math.exp(-(dist * dist) / 3.0);
        return lerp(c, FLARE, flare);
    }

    static int lerp(int a, int b, float t) {
        t = Math.max(0F, Math.min(1F, t));
        int r = Math.round(((a >> 16) & 255) + (((b >> 16) & 255) - ((a >> 16) & 255)) * t);
        int g = Math.round(((a >> 8) & 255) + (((b >> 8) & 255) - ((a >> 8) & 255)) * t);
        int bl = Math.round((a & 255) + ((b & 255) - (a & 255)) * t);
        return (r << 16) | (g << 8) | bl;
    }

    // --- крылья --------------------------------------------------------------------------------------

    /**
     * Поза левого крыла (правое — зеркально): повороты корня в радианах, сдвиг по высоте в пикселях модели и
     * сгиб среднего сустава ({@code joint}: чем ближе к нулю, тем шире раскрыта перепонка).
     */
    public record WingPose(float xRot, float yRot, float zRot, float y, float joint) {}

    private static final float JOINT_FOLDED = (float) Math.toRadians(-60);
    private static final float JOINT_OPEN = (float) Math.toRadians(-32.5);

    /**
     * Частота взмахов (радиан фазы за тик): {@code air} 0 — на земле, 1 — в воздухе; {@code moving} 0..1 — насколько
     * быстро летит. Клиент копит фазу сам ({@code phase += freq}), чтобы смена частоты не дёргала крыло.
     */
    public static float flapFreq(float air, float moving) {
        return lerpF(0.125F, lerpF(0.22F, 0.36F, moving), air);
    }

    /** Целевая поза: к ней клиент плавно подтягивает крылья ({@link #approach}). */
    public static WingPose target(float air, boolean crouch, float moving, float phase) {
        air = clamp01(air);
        moving = clamp01(moving);
        float k0 = crouch ? 0.7F : 0.4F;
        float n0 = crouch ? 0.09F : 0F;
        float m0 = crouch ? 0F : -1F;
        float x = lerpF(k0, 0.35F, air);
        float z = lerpF(-0.5F, -1.25F, air);
        float yRot = lerpF(n0, 0F, air);
        float y = lerpF(m0, -1F, air);
        float amp = lerpF(0.1F, lerpF(0.55F, 0.85F, moving), air);
        x += (float) Math.sin(phase) * amp;
        return new WingPose(x, yRot, z, y, lerpF(JOINT_FOLDED, JOINT_OPEN, air));
    }

    /** Шаг сглаживания: доля {@code k} пути от текущего значения к цели. */
    public static float approach(float current, float target, float k) {
        return current + (target - current) * clamp01(k);
    }

    private static float lerpF(float a, float b, float t) {
        return a + (b - a) * clamp01(t);
    }

    private static float clamp01(float v) {
        return Math.max(0F, Math.min(1F, v));
    }
}
