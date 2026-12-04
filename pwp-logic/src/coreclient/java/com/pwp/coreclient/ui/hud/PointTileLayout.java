package com.pwp.coreclient.ui.hud;

import com.pwp.coreclient.ui.layout.Rect;

/**
 * Плашка точки захвата и баннер события «как в Squad» (UI-31, этап 1.3; {@code wiki_capture_point_widgets.jpg}):
 *
 * <pre>
 *  плашка (верх-право, рядом с точкой):      баннер (верх-центр, событие заменяет плашку):
 *  ┌────────┐                                 ┌───────────────────────────────────────┐
 *  │ [флаг] │  флаг владельца                 │ ИМЯ ТОЧКИ    ◇[флаг]◇    ЗАХВАЧЕНА    │
 *  │ ▬▬▬▬░░ │  полоса хода захвата             └───────────────────────────────────────┘
 *  │  Имя   │  имя (до двух строк)            не влезает в строку — имя над ромбом, состояние под ним
 *  └────────┘
 * </pre>
 *
 * Тёмная подложка, без рамки и без значков в шапке. Ширина плашки — по флагу, шире только под имя (не шире
 * {@link #TILE_MAX_W}); имя длиннее — переносом в две строки, многоточие — только на третьей. Размеры в базовых
 * единицах, прямоугольники — GUI-пиксели (масштаб HUD {@code s}). Чистая логика без Minecraft.
 */
public final class PointTileLayout {
    private PointTileLayout() {}

    /** Флаг 64×36 текстуры → 40×22 базовых единиц. */
    public static final int FLAG_W = 40;

    public static final int FLAG_H = 22;
    public static final int PAD = 4;
    /** Полоса хода: ≈ четверть высоты флага, как на кадре; в неё влезают шевроны 3×5. */
    public static final int BAR_H = 5;
    /** Зазоры: флаг → полоса, полоса → имя. */
    public static final int GAP_BAR = 2;

    public static final int GAP_NAME = 3;
    public static final int LINE_H = 10;
    public static final int TILE_MIN_W = FLAG_W + 2 * PAD;
    public static final int TILE_MAX_W = 96;
    /** Строк имени не больше этого. */
    public static final int NAME_LINES = 2;

    /** Баннер: ромб с флагом, отступы, зазор между частями. */
    public static final int DIAMOND = 22;

    public static final int BANNER_PAD = 6;
    public static final int BANNER_GAP = 8;
    public static final int BANNER_H = DIAMOND + 2 * BANNER_PAD;

    /** Ширина плашки (базовые единицы) под имя шириной {@code nameW} в одну строку. */
    public static int tileWidth(int nameW) {
        return Math.max(TILE_MIN_W, Math.min(TILE_MAX_W, nameW + 2 * PAD));
    }

    /** Ширина под текст имени в плашке (базовые единицы). */
    public static int tileTextWidth(int tileW) {
        return Math.max(0, tileW - 2 * PAD);
    }

    /** Высота плашки (базовые единицы) для {@code lines} строк имени. */
    public static int tileHeight(int lines) {
        int l = Math.max(1, Math.min(NAME_LINES, lines));
        return PAD + FLAG_H + GAP_BAR + BAR_H + GAP_NAME + l * LINE_H + PAD - 1;
    }

    /**
     * Плашка у правого края {@code column} (GUI) с верхом {@code y} (GUI; обычно выдан стеком колонки).
     *
     * @return прямоугольник GUI; нулевой — не влезает по ширине колонки
     */
    public static Rect tile(Rect column, float s, int tileW, int lines, int y) {
        int w = Math.round(tileW * s);
        int h = Math.round(tileHeight(lines) * s);
        if (w > column.w() || w <= 0) return Rect.of(0, 0, 0, 0);
        return Rect.of(column.right() - w, y, w, h);
    }

    /** Вид баннера по лестнице сокращения (свод, раздел 24): от широкого к узкому. */
    public enum BannerMode {
        /** Имя · ромб · состояние в одну строку (как у Squad). */
        ROW,
        /** Имя строкой сверху (до двух строк), ниже ромб и состояние. */
        NAME_OVER,
        /** Имя (до трёх строк), ромб, состояние — каждое своей строкой. */
        COLUMN,
        /** Низкий столбец: имя и состояние текстом, без ромба. */
        TEXT,
        /** Не влезает даже столбиком — баннер не рисуется. */
        NONE
    }

    /**
     * Баннер: вид, прямоугольник (GUI), строки имени.
     *
     * @param nameLines имя, разбитое по строкам для этого вида
     */
    public record Banner(
            BannerMode mode,
            Rect rect,
            java.util.List<String> nameLines,
            int baseW,
            int baseH,
            float scale,
            boolean shortState) {
        Banner withShort() {
            return new Banner(mode, rect, nameLines, baseW, baseH, scale, true);
        }
    }

    /**
     * Баннер с лестницей сокращения (свод, раздел 24): вид ({@link #banner}) → при крупном масштабе HUD тот же расчёт при
     * ×1 (не мельче ×1 GUI) → короткая форма слова состояния из словаря ({@code stateShortW}: «СБИТА» вместо
     * «НЕЙТРАЛИЗОВАНА»). Многоточия нет ни на одной ступени.
     */
    public static Banner bannerFit(
            Rect column,
            float s,
            String name,
            int stateW,
            int stateShortW,
            int y,
            java.util.function.ToIntFunction<String> width) {
        Banner b = banner(column, s, name, stateW, y, width);
        if (b.mode() == BannerMode.NONE && s > 1F) b = banner(column, 1F, name, stateW, y, width);
        if (b.mode() != BannerMode.NONE || stateShortW >= stateW) return b;
        Banner sh = banner(column, s, name, stateShortW, y, width);
        if (sh.mode() == BannerMode.NONE && s > 1F) sh = banner(column, 1F, name, stateShortW, y, width);
        return sh.mode() == BannerMode.NONE ? b : sh.withShort();
    }

    /**
     * Баннер события по центру {@code column} (GUI-полоса верх-центра) с верхом {@code y}: ступени лестницы
     * {@link BannerMode#ROW} → {@link BannerMode#NAME_OVER} → {@link BannerMode#COLUMN}; имя переносится по словам.
     *
     * @param name имя точки (как будет нарисовано, капсом)
     * @param stateW ширина слова состояния (базовые единицы)
     * @param width ширина строки шрифта (базовые единицы)
     */
    public static Banner banner(
            Rect column, float s, String name, int stateW, int y, java.util.function.ToIntFunction<String> width) {
        int maxBase = (int) Math.floor(column.w() / s);
        int maxText = maxBase - 2 * BANNER_PAD;
        int nameW = width.applyAsInt(name);
        int bw;
        int bh;
        BannerMode mode;
        java.util.List<String> lines;
        if (2 * BANNER_PAD + nameW + BANNER_GAP + DIAMOND + BANNER_GAP + stateW <= maxBase) {
            mode = BannerMode.ROW;
            lines = java.util.List.of(name);
            bw = 2 * BANNER_PAD + nameW + BANNER_GAP + DIAMOND + BANNER_GAP + stateW;
            bh = BANNER_H;
        } else if (DIAMOND + BANNER_GAP + stateW <= maxText && fits(name, maxText, 2, width)) {
            mode = BannerMode.NAME_OVER;
            lines = com.pwp.coreclient.ui.layout.TextFit.wrap(name, maxText, 2, width);
            bw = 2 * BANNER_PAD + Math.max(widest(lines, width), DIAMOND + BANNER_GAP + stateW);
            bh = BANNER_PAD + lines.size() * LINE_H + 2 + DIAMOND + BANNER_PAD;
        } else if (Math.max(DIAMOND, stateW) <= maxText && fits(name, maxText, 3, width)) {
            mode = BannerMode.COLUMN;
            lines = com.pwp.coreclient.ui.layout.TextFit.wrap(name, maxText, 3, width);
            bw = 2 * BANNER_PAD + Math.max(widest(lines, width), Math.max(DIAMOND, stateW));
            bh = BANNER_PAD + lines.size() * LINE_H + 2 + DIAMOND + 2 + LINE_H + BANNER_PAD;
        } else {
            return new Banner(BannerMode.NONE, Rect.of(0, 0, 0, 0), java.util.List.of(), 0, 0, s, false);
        }
        int w = Math.round(bw * s);
        int h = Math.round(bh * s);
        if (y + h > column.bottom() && stateW <= maxText && fits(name, maxText, 3, width)) {
            // низкий столбец (крупный масштаб HUD): последний шаг — без ромба, имя и состояние текстом
            mode = BannerMode.TEXT;
            lines = com.pwp.coreclient.ui.layout.TextFit.wrap(name, maxText, 3, width);
            bw = 2 * BANNER_PAD + Math.max(widest(lines, width), stateW);
            bh = BANNER_PAD + lines.size() * LINE_H + 2 + LINE_H + BANNER_PAD;
            w = Math.round(bw * s);
            h = Math.round(bh * s);
        }
        if (y + h > column.bottom())
            return new Banner(BannerMode.NONE, Rect.of(0, 0, 0, 0), java.util.List.of(), 0, 0, s, false);
        return new Banner(mode, Rect.of(column.centerX() - w / 2, y, w, h), lines, bw, bh, s, false);
    }

    /** Имя переносится по словам в {@code maxLines} строк без обрезки и без разрыва слова. */
    static boolean fits(String text, int maxW, int maxLines, java.util.function.ToIntFunction<String> width) {
        for (String word : text.trim().split(" +")) if (width.applyAsInt(word) > maxW) return false;
        java.util.List<String> all = com.pwp.coreclient.ui.layout.TextFit.wrap(text, maxW, 0, width);
        return all.size() <= maxLines;
    }

    private static int widest(java.util.List<String> lines, java.util.function.ToIntFunction<String> width) {
        int w = 0;
        for (String l : lines) w = Math.max(w, width.applyAsInt(l));
        return w;
    }
}
