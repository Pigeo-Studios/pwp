package com.pwp.coreclient.ui;

/**
 * Радиальное меню по клавише, как в Squad (SQUAD_UI §18, §24): **держи → наведи → отпусти** выбирает сектор под
 * курсором; **короткое нажатие** открывает меню «по щелчку» — оно остаётся на экране, в нём кликают мышью, повторная
 * клавиша или клик мимо кольца закрывают.
 *
 * <p>Порог — {@link #TAP_MS}: отпустил раньше — это щелчок (меню остаётся), позже — удержание (решает сектор под
 * курсором при отпускании: есть — выбрать, нет — закрыть без действия).
 */
public final class HoldToSelect {
    private HoldToSelect() {}

    /** Короче — щелчок (меню остаётся открытым), длиннее — удержание. */
    public static final long TAP_MS = 250L;

    /** Что сделать при отпускании клавиши меню. */
    public enum Release {
        /** Короткое нажатие: меню остаётся, дальше — клики мышью. */
        KEEP_OPEN,
        /** Удержание и курсор на секторе: выбрать его. */
        SELECT,
        /** Удержание, курсор не на секторе (центр, мимо): закрыть без действия. */
        CLOSE
    }

    /**
     * @param heldMs сколько клавиша была нажата (мс, ≥ 0)
     * @param overSector курсор над доступным для выбора сектором
     */
    public static Release onRelease(long heldMs, boolean overSector) {
        if (heldMs < TAP_MS) return Release.KEEP_OPEN;
        return overSector ? Release.SELECT : Release.CLOSE;
    }

    /**
     * Насколько дальше внешнего радиуса кольца сектор ещё выбирается направлением (курсор «проскочил» край).
     * Дальше — «мимо кольца»: наведения нет, клик закрывает меню без действия (Squad: мимо — закрыть).
     */
    public static final float OUTSIDE_FACTOR = 1.5F;

    /** Курсор на расстоянии {@code dist} от центра — мимо кольца внешнего радиуса {@code r1}. */
    public static boolean outsideRing(double dist, float r1) {
        return r1 > 0 && dist > r1 * OUTSIDE_FACTOR;
    }

    /** Повторное нажатие клавиши меню, когда оно уже открыто «по щелчку», — закрыть (как в Squad той же клавишей). */
    public static boolean closesOnRepress(boolean openedByTap) {
        return openedByTap;
    }
}
