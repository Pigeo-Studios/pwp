package com.pwp.coreclient.ui.layout;

import java.util.List;
import java.util.function.ToIntFunction;

/**
 * Подпись в центре радиального меню 2 (как в Squad: в секторах только значки, полное имя и цена — в центре). Текст
 * переносится только по словам: слово никогда не рвётся («Колючк / а» — регрессия галереи 01.12) и не обрезается
 * «…». Если самое длинное слово не помещается — подпись мельчает ступенями {@link #STEPS}.
 *
 * <p>Ширина строки — хорда круга центра на высоте блока: у двух строк в середине круга места больше, чем у вписанного
 * квадрата.
 */
public final class RadialCenterText {
    private RadialCenterText() {}

    /** Ступени масштаба: сначала целый размер, мельче — только когда слово не влезает. */
    public static final float[] STEPS = {1F, 0.875F, 0.75F, 0.625F, 0.5F};

    /** Поле от кромки круга центра, px. */
    public static final int PAD = 3;

    /**
     * Строки и масштаб подписи.
     *
     * @param lines строки (каждое слово целиком)
     * @param scale масштаб шрифта (1 — как есть)
     */
    public record Fit(List<String> lines, float scale) {}

    /** Ширина хорды круга радиуса {@code r} для блока высоты {@code blockH} по центру (минус поля). */
    public static int chordWidth(double r, double blockH) {
        double half = blockH / 2.0;
        if (half >= r) return 0;
        return (int) Math.floor(2 * Math.sqrt(r * r - half * half)) - 2 * PAD;
    }

    /**
     * Подобрать строки и масштаб: не больше {@code maxLines} строк, ни одно слово не шире строки. Не нашлось даже на
     * мельчайшей ступени — мельчайшая ступень и столько строк, сколько нужно (без обрезки).
     *
     * @param r радиус круга центра
     * @param lineH высота строки при масштабе 1 (шрифт + межстрочный)
     */
    public static Fit fit(String text, double r, int lineH, int maxLines, ToIntFunction<String> width) {
        if (text == null || text.isBlank()) return new Fit(List.of(), 1F);
        int longest = longestWord(text, width);
        for (float s : STEPS) {
            for (int n = 1; n <= Math.max(1, maxLines); n++) {
                int w = (int) Math.floor(chordWidth(r, n * lineH * s) / s);
                if (w <= 0 || longest > w) continue;
                List<String> lines = TextFit.wrap(text, w, 0, width);
                if (lines.size() <= n) return new Fit(lines, s);
            }
        }
        float s = STEPS[STEPS.length - 1];
        int w = Math.max(longest, (int) Math.floor(chordWidth(r, lineH * s) / s));
        return new Fit(TextFit.wrap(text, w, 0, width), s);
    }

    /**
     * Как {@link #fit}, но шрифт не мельче {@code minScale} (свод, раздел 24 п. 10: текст не ниже ×1 при GUI 2 — при
     * GUI 3 это {@code 2/3}). Не влезло без разрыва слова и без «…» — {@code null}: экран показывает полный текст в
     * подсказке сбоку, а не ужимает его до нечитаемого.
     */
    public static Fit fitMin(
            String text, double r, int lineH, int maxLines, ToIntFunction<String> width, float minScale) {
        if (text == null || text.isBlank()) return new Fit(List.of(), 1F);
        int longest = longestWord(text, width);
        for (float s : STEPS) {
            if (s < minScale - 1e-4F) break;
            for (int n = 1; n <= Math.max(1, maxLines); n++) {
                int w = (int) Math.floor(chordWidth(r, n * lineH * s) / s);
                if (w <= 0 || longest > w) continue;
                List<String> lines = TextFit.wrap(text, w, 0, width);
                if (lines.size() <= n) return new Fit(lines, s);
            }
        }
        return null;
    }

    /**
     * Подобрать строки при одном масштабе {@code s} (крупная подпись центра — ×1,5 и цена ×2, как у Squad): не больше
     * {@code maxLines} строк, слово целиком. Не влезло — {@code null}.
     */
    public static Fit fitAt(String text, double r, int lineH, int maxLines, ToIntFunction<String> width, float s) {
        if (text == null || text.isBlank()) return new Fit(List.of(), s);
        int longest = longestWord(text, width);
        for (int n = 1; n <= Math.max(1, maxLines); n++) {
            int w = (int) Math.floor(chordWidth(r, n * lineH * s) / s);
            if (w <= 0 || longest > w) continue;
            List<String> lines = TextFit.wrap(text, w, 0, width);
            if (lines.size() <= n) return new Fit(lines, s);
        }
        return null;
    }

    /**
     * Масштаб не меньше 1, ближайший снизу к {@code want}, при котором пиксель шрифта — целое число пикселей окна (GUI
     * 2: ×1,5 = 3 px; GUI 3: ×1,5 → ×4/3 = 4 px) — крупный текст без мыла.
     */
    public static float crisp(float want, double guiScale) {
        if (guiScale <= 0 || want <= 1F) return 1F;
        double px = Math.floor(want * guiScale + 1e-6);
        return (float) Math.max(1.0, px / guiScale);
    }

    /** Наименьший масштаб подписи при масштабе GUI {@code guiScale}: ×1 при GUI 2 (при GUI 3 — 2/3, не больше 1). */
    public static float minScaleFor(double guiScale) {
        if (guiScale <= 0) return 1F;
        return (float) Math.min(1.0, 2.0 / guiScale);
    }

    /** Ширина самого длинного слова. */
    public static int longestWord(String text, ToIntFunction<String> width) {
        int w = 0;
        for (String word : text.trim().split("[ \n]+")) w = Math.max(w, width.applyAsInt(word));
        return w;
    }
}
