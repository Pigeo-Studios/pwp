package com.pwp.coreclient.ui.layout;

/**
 * Прокручиваемый список без строк, срезанных посреди (UI_DESIGN_SYSTEM, раздел 24 п. 6): «обрезанный край не должен
 * падать на середину строки». Строки разной высоты (роли с причиной, карточки с описанием) — поэтому не «кратно
 * строке», а по фактическим границам строк: область заканчивается на нижней границе последней строки, которая влезла
 * целиком, а частично видимые строки не рисуются (их видно после прокрутки).
 */
public final class ViewportFit {
    private ViewportFit() {}

    /** Строка [{@code top}, {@code bottom}) целиком внутри области [{@code areaTop}, {@code areaBottom}). */
    public static boolean fullyInside(int top, int bottom, int areaTop, int areaBottom) {
        return top >= areaTop && bottom <= areaBottom;
    }

    /**
     * Высота области, начинающейся в {@code top}, не больше {@code maxH}, которая кончается на границе строки:
     * наибольшая {@code bottom - top} среди {@code bottoms}, что не больше {@code maxH}. Ни одна строка не влезает
     * целиком — {@code maxH} (одна высокая строка всё равно видна с прокруткой).
     */
    public static int snapHeight(int[] bottoms, int top, int maxH) {
        int best = -1;
        for (int b : bottoms) {
            int h = b - top;
            if (h > 0 && h <= maxH && h > best) best = h;
        }
        return best > 0 ? best : maxH;
    }
}
