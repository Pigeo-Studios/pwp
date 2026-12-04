package com.pwp.coreclient.ui.layout;

/**
 * Карточка роли в центре радиалки смены роли (Squad J_0026: значок, название, силуэт ствола, имя ствола, ряд значков
 * снаряжения, полоса цены). Блоки идут стопкой по центру круга ({@link RadialMenuLayout#centerStack}); не влезают —
 * лишние убираются по очереди {@code dropOrder} (сначала второстепенные), а не ужимаются шрифтом. Что убрано, экран
 * показывает в подсказке сбоку.
 */
public final class RoleCardFit {
    private RoleCardFit() {}

    /**
     * Какие блоки оставить.
     *
     * @param heights высоты блоков сверху вниз (0 — блока нет)
     * @param widths ширины блоков
     * @param dropOrder индексы блоков в порядке, в котором их можно убирать; блоков вне списка не трогают
     * @return keep[i] — блок i остаётся; если не встают и одни обязательные — обязательные всё равно true, {@code
     *     fits} узнаётся повторным {@link RadialMenuLayout#centerStack}
     */
    public static boolean[] choose(int cy, float inner, int gap, int[] heights, int[] widths, int[] dropOrder) {
        int n = heights.length;
        boolean[] keep = new boolean[n];
        for (int i = 0; i < n; i++) keep[i] = heights[i] > 0;
        int next = 0;
        while (!fits(cy, inner, gap, heights, widths, keep) && next < dropOrder.length) {
            int d = dropOrder[next++];
            if (d >= 0 && d < n) keep[d] = false;
        }
        return keep;
    }

    /** Стопка из оставленных блоков вписана в круг. */
    public static boolean fits(int cy, float inner, int gap, int[] heights, int[] widths, boolean[] keep) {
        return RadialMenuLayout.centerStack(cy, inner, gap, masked(heights, keep), masked(widths, keep))
                .fits();
    }

    /** Значения только оставленных блоков (прочие — 0). */
    public static int[] masked(int[] values, boolean[] keep) {
        int[] out = new int[values.length];
        for (int i = 0; i < values.length; i++) out[i] = keep[i] ? values[i] : 0;
        return out;
    }
}
