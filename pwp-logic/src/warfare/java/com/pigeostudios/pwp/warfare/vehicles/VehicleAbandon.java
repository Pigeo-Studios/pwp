package com.pigeostudios.pwp.warfare.vehicles;

/**
 * Брошенная техника (как в Squad): машина без экипажа, рядом с которой нет своих и которая стоит вне мейна, через
 * {@code limitTicks} возвращается в пул — площадка снова отсчитывает таймер выезда. Раньше брошенная машина навсегда
 * держала слот «занятым». Тикеты за возврат не снимаются (машину не уничтожил враг).
 *
 * <p>Состояние одной машины — метка «брошена с» ({@code -1} — не брошена), хранит вызывающий.
 */
public final class VehicleAbandon {
    private VehicleAbandon() {}

    /** Шаг: что делать с машиной. */
    public enum Action {
        /** Не брошена или ещё рано. */
        KEEP,
        /** Срок вышел — вернуть в пул. */
        RETURN
    }

    /** Новая метка «брошена с»: не брошена — сброс, брошена впервые — сейчас, иначе прежняя. */
    public static long since(long prevSince, long now, boolean crewed, boolean friendlyNear, boolean inMain) {
        boolean abandoned = !crewed && !friendlyNear && !inMain;
        if (!abandoned) return -1L;
        return prevSince < 0 ? now : prevSince;
    }

    /** Машина у своей площадки (в блоках) — не брошена, даже если чанк выгружен и рядом никого. */
    public static final double PAD_RADIUS = 12.0;

    public static boolean parkedAtPad(double distSqToPad) {
        return distSqToPad <= PAD_RADIUS * PAD_RADIUS;
    }

    public static Action step(long since, long now, long limitTicks) {
        if (since < 0 || limitTicks <= 0) return Action.KEEP;
        return now - since >= limitTicks ? Action.RETURN : Action.KEEP;
    }

    /** За сколько секунд до возврата предупредить команду (как в Squad — «машина брошена»). */
    public static final int WARN_SECONDS = 60;

    /**
     * Пора предупредить команду: машина брошена, до возврата осталось не больше {@link #WARN_SECONDS} и
     * предупреждения по этой машине ещё не было (его снимает возврат экипажа/своих — метка «брошена с» сбрасывается).
     */
    public static boolean shouldWarn(long since, long now, long limitTicks, boolean alreadyWarned) {
        if (alreadyWarned || since < 0 || limitTicks <= 0) return false;
        int left = secondsLeft(since, now, limitTicks);
        return left > 0 && left <= WARN_SECONDS;
    }

    /** Секунд до возврата (для предупреждения), 0 — не брошена или уже пора. */
    public static int secondsLeft(long since, long now, long limitTicks) {
        if (since < 0) return 0;
        long left = since + limitTicks - now;
        return left <= 0 ? 0 : (int) ((left + 19) / 20);
    }
}
