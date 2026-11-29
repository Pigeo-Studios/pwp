package com.pwp.coreclient.ui.layout;

/**
 * Геометрия подписей радиального меню. Ширина подписи ограничена не только толщиной кольца, но и хордой сектора на
 * среднем радиусе: при 6–8 пунктах прежняя формула «толщина × 1.5» давала подписи шире сектора — они налезали на
 * соседей или резались до «…» (плейтест 29.11). Радиус меню растёт под самую длинную подпись в пределах экрана.
 */
public final class RadialLayout {
    private RadialLayout() {}

    /** Доля хорды, отданная тексту (зазор до соседнего сектора). */
    public static final double CHORD_USE = 0.86;

    /** Подпись шире толщины кольца во столько раз не уходит (у одного-двух пунктов хорда огромна). */
    public static final double RING_SPAN = 2.2;

    /**
     * Ширина подписи сектора: {@code mid} — средний радиус, {@code stepDeg} — угол сектора, {@code ring} — толщина
     * кольца.
     */
    public static int labelWidth(double mid, double stepDeg, double ring) {
        double byRing = ring * RING_SPAN;
        if (stepDeg >= 180) return (int) Math.floor(byRing);
        double chord = 2 * mid * Math.sin(Math.toRadians(stepDeg / 2)) * CHORD_USE;
        return (int) Math.floor(Math.max(1, Math.min(chord, byRing)));
    }

    /**
     * Внешний радиус, при котором подпись шириной {@code need} влезает в сектор; {@code innerRatio} — внутренний
     * радиус / внешний. Результат — в [{@code min}, {@code max}].
     */
    public static float outerFor(int need, double stepDeg, double innerRatio, float min, float max) {
        double perOuterByRing = (1 - innerRatio) * RING_SPAN;
        double perOuter = perOuterByRing;
        if (stepDeg < 180) {
            double mid = (1 + innerRatio) / 2;
            perOuter = Math.min(perOuter, 2 * mid * Math.sin(Math.toRadians(stepDeg / 2)) * CHORD_USE);
        }
        double r = need / perOuter;
        return (float) Math.max(min, Math.min(max, Math.ceil(r)));
    }

    /**
     * Сколько ширины нужно подписи, чтобы встать в {@code lines} строк: не меньше самого длинного слова и не меньше
     * ширины / строк.
     */
    public static int need(int fullWidth, int longestWord, int lines) {
        return Math.max(longestWord, (int) Math.ceil(fullWidth / (double) Math.max(1, lines)));
    }
}
