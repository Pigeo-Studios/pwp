package com.pwp.coreclient.ui.layout;

/**
 * Масштаб «плотного» экрана (деплой, табло, карта, итоги — как в Squad: текст подписей ≈ 1,2 % высоты кадра). Такой
 * экран рисуется не крупнее GUI {@link #CAP}, чтобы колонки, строки и подписи встали в те же доли кадра, что у Squad;
 * в маленьком окне масштаб не поднимается — экрану нужно хотя бы {@link #MIN_W} × {@link #MIN_H} единиц GUI: это
 * минимальное окно свода 854 × 480 при GUI 2 (UI_DESIGN_SYSTEM, раздел 20). Прежние 640 × 360 роняли такое окно в
 * GUI 1 — весь текст выходил ×0,5 (TINY_TEXT в проверке 854 × 480, 02.12).
 *
 * <p>Решение владельца №1 (01.12.2026): плотные экраны — в масштабе GUI 2, образец — экран галереи
 * {@code core.type_scale}.
 */
public final class DenseScale {
    private DenseScale() {}

    /** Потолок масштаба плотного экрана. */
    public static final int CAP = 2;

    /** Меньше этого (в единицах GUI) плотному экрану тесно — масштаб снижается до 1. */
    public static final int MIN_W = 427;

    public static final int MIN_H = 240;

    /**
     * Масштаб окна для плотного экрана: не больше {@code normal} (то, что дал бы обычный путь, в том числе ползунок
     * «Размер экранов PWP»), не больше {@link #CAP} и такой, чтобы экран остался не меньше {@link #MIN_W} ×
     * {@link #MIN_H}. Никогда не меньше 1.
     *
     * @param normal масштаб окна без правила плотности
     * @param windowW ширина окна, физические пиксели
     * @param windowH высота окна, физические пиксели
     */
    public static double target(double normal, int windowW, int windowH) {
        if (Double.isNaN(normal) || normal <= 0) return 1.0;
        int room = (int) Math.floor(Math.min(windowW / (double) MIN_W, windowH / (double) MIN_H));
        double cap = Math.max(1, Math.min(CAP, room));
        return Math.max(1.0, Math.min(normal, cap));
    }
}
