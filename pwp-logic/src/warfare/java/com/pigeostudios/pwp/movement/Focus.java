package com.pigeostudios.pwp.movement;

/**
 * «Фокус», как в Squad: при прицеливании зажатая клавиша задерживает дыхание — прицел качается меньше и картинка
 * чуть приближается. Дыхания хватает на {@link #HOLD_TICKS}, восстанавливается за {@link #RECOVER_TICKS}; выдохся —
 * снова можно с {@link #RESUME}. Под огнём (подавление) дыхание не задержать, приближение остаётся (Squad 10.6).
 *
 * <p>Состояние — запас дыхания 0…1; считается на клиенте: раскачку прицела и так применяет клиент ({@link AimSway}).
 */
public final class Focus {
    private Focus() {}

    public static final int HOLD_TICKS = 20 * 6;
    public static final int RECOVER_TICKS = 20 * 5;
    /** С какого запаса дыхания можно снова задержать его после полного выдоха. */
    public static final float RESUME = 0.3F;
    /** Во сколько раз меньше раскачка с задержанным дыханием. */
    public static final float SWAY_FACTOR = 0.35F;
    /** Множитель FOV при фокусе (приближение ~1,2×). */
    public static final float ZOOM = 0.85F;

    /** Запас дыхания после тика. {@code holding} — фокус сейчас действует. */
    public static float tick(float breath, boolean holding) {
        float b = holding ? breath - 1F / HOLD_TICKS : breath + 1F / RECOVER_TICKS;
        return Math.max(0F, Math.min(1F, b));
    }

    /**
     * Действует ли фокус в этот тик.
     *
     * @param wants клавиша зажата и игрок целится
     * @param wasActive фокус действовал в прошлый тик
     */
    public static boolean active(boolean wants, boolean wasActive, float breath) {
        if (!wants || breath <= 0F) return false;
        return wasActive || breath >= RESUME;
    }

    /** Множитель раскачки от усталости и ранения: под огнём дыхание не задержать. */
    public static float swayFactor(boolean active, boolean suppressed) {
        return active && !suppressed ? SWAY_FACTOR : 1F;
    }
}
