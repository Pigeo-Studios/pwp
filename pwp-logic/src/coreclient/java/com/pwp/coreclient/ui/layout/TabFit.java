package com.pwp.coreclient.ui.layout;

/**
 * Ширины верхних вкладок-навигации (UI_DESIGN_SYSTEM, раздел 6: 90 × 16, зазор 8) по лестнице раздела 24 — вместо
 * вылезания за контейнер (проверка 02.12: «ПРАВИЛА» торчала из колонки витрины и заходила на соседнюю):
 *
 * <ol>
 *   <li>каждая вкладка не уже {@code min}, но и не уже подписи с полями;
 *   <li>не влезло — каждая ровно по подписи с полями;
 *   <li>не влезло — зазор сжимается до {@code minGap};
 *   <li>не влезло и так — {@link Fit#fits} = false: экран берёт вкладки раздела (равные, подпись по ширине).
 * </ol>
 */
public final class TabFit {
    private TabFit() {}

    /**
     * Раскладка вкладок.
     *
     * @param widths ширина каждой вкладки
     * @param gap зазор между вкладками
     * @param fits всё влезло в отведённую ширину
     */
    public record Fit(int[] widths, int gap, boolean fits) {
        public int total() {
            int w = 0;
            for (int i = 0; i < widths.length; i++) w += widths[i] + (i > 0 ? gap : 0);
            return w;
        }
    }

    /**
     * @param textW ширина каждой подписи
     * @param avail отведённая ширина
     * @param min минимальная ширина вкладки (90)
     * @param pad поля подписи (слева + справа)
     * @param gap обычный зазор (8)
     * @param minGap наименьший зазор (4)
     */
    public static Fit nav(int[] textW, int avail, int min, int pad, int gap, int minGap) {
        int n = textW.length;
        int[] wide = new int[n];
        int[] tight = new int[n];
        for (int i = 0; i < n; i++) {
            tight[i] = textW[i] + pad;
            wide[i] = Math.max(min, tight[i]);
        }
        Fit f = new Fit(wide, gap, true);
        if (f.total() <= avail) return f;
        f = new Fit(tight, gap, true);
        if (f.total() <= avail) return f;
        f = new Fit(tight, minGap, true);
        if (f.total() <= avail) return f;
        return new Fit(tight, minGap, false);
    }
}
