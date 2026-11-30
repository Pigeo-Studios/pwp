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

    /** Доля толщины кольца, отданная подписи по радиусу (зазор до кромки сектора). */
    public static final double RING_USE = 0.92;

    /** Подпись уже этого не сжимается (одно короткое слово всё равно встаёт). */
    public static final int MIN_LABEL_W = 24;

    /**
     * Ширина подписи с учётом угла сектора и высоты блока (иконка + строки): горизонтальный текст у боковых
     * секторов идёт поперёк кольца и не должен вылезать за его кромки, у диагональных — углы блока не выходят за
     * хорду на внутреннем краю блока (плейтест 29.11: «Командир: авиаудар» упиралась в кромку сектора).
     *
     * @param angleDeg направление на центр сектора (0 — вверх, по часовой)
     * @param blockH высота блока подписи, px
     */
    public static int labelWidthAt(double mid, double stepDeg, double ring, double angleDeg, double blockH) {
        double base = labelWidth(mid, stepDeg, ring);
        double a = Math.toRadians(angleDeg);
        double c = Math.abs(Math.cos(a)), sn = Math.abs(Math.sin(a));
        double w = base;
        // поперёк кольца: w·sin + h·cos ≤ толщина кольца
        if (sn > 1e-3) w = Math.min(w, (ring * RING_USE - blockH * c) / sn);
        // вдоль хорды на внутреннем краю блока: w·cos + h·sin ≤ хорда
        if (stepDeg < 180 && c > 1e-3) {
            double r = Math.max(1, mid - blockH / 2);
            double chord = 2 * r * Math.sin(Math.toRadians(stepDeg / 2)) * CHORD_USE;
            w = Math.min(w, (chord - blockH * sn) / c);
        }
        return (int) Math.floor(Math.max(Math.min(MIN_LABEL_W, base), w));
    }

    /**
     * Наименьший внешний радиус, при котором {@link #labelWidthAt} сектора даёт подписи не меньше {@code need} — та же
     * формула, что при рисовании, с высотой блока. Без неё {@link #outerForRing} не учитывал иконку и строки: у боковых
     * секторов шести-семи пунктов («Логистика», «Оборона») слово рвалось по буквам при свободном месте на экране
     * (UX-аудит 30.11). Результат — в [{@code min}, {@code max}].
     */
    public static float outerForLabel(
            int need, double stepDeg, double angleDeg, double blockH, double innerRatio, float min, float max) {
        for (float r = Math.max(1F, (float) Math.ceil(min)); r < max; r += 1F) {
            double ring = r * (1 - innerRatio);
            double mid = r * (1 + innerRatio) / 2;
            if (labelWidthAt(mid, stepDeg, ring, angleDeg, blockH) >= need) return r;
        }
        return max;
    }

    /** Внешний радиус, при котором подпись шириной {@code need} встаёт поперёк кольца бокового сектора. */
    public static float outerForRing(int need, double innerRatio, float min, float max) {
        double r = need / ((1 - innerRatio) * RING_USE);
        return (float) Math.max(min, Math.min(max, Math.ceil(r)));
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
