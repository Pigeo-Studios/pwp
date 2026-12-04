package com.pwp.coreclient.ui.layout;

/**
 * Разметка экрана по своду UI_DESIGN_SYSTEM (разделы 2, 17, 18, 20) — одна для экранов и для сетки-наложения галереи
 * {@code /pwpui}: поле 1,5 % (12–24), шапка — верхние 15 %, нижняя панель — с 94 %, колонки шаблона А
 * (25,5 / 21,5 / 52 % с зазором 0,8 %), шаблона Б (65 / 35 %), шесть якорей и вертикальный шаг 4.
 */
public final class GridGuide {
    private GridGuide() {}

    public static final double MARGIN_FRACTION = 0.015;
    public static final int MARGIN_MIN = 12;
    public static final int MARGIN_MAX = 24;
    public static final double GAP_FRACTION = 0.008;
    public static final double HEADER_FRACTION = 0.15;
    public static final double FOOTER_FRACTION = 0.94;
    /** Шаг вертикального ритма. */
    public static final int STEP = 4;
    /** Колонки шаблона А: отряды · роли и точки · основной объект. */
    public static final double[] COLUMNS_A = {25.5, 21.5, 52};
    /** Колонки шаблона Б: список · деталь. */
    public static final double[] COLUMNS_B = {65, 35};

    /** Поле экрана: 1,5 % ширины в пределах 12–24 (при очень узком экране — не больше 1/8 ширины). */
    public static int margin(int screenW) {
        int m = (int) Math.round(screenW * MARGIN_FRACTION);
        m = Math.max(MARGIN_MIN, Math.min(MARGIN_MAX, m));
        return Math.min(m, Math.max(0, screenW / 8));
    }

    /** Зазор между колонками: 0,8 % ширины, не меньше 4, кратно 4 не требуется (свод: 8 при GUI 2). */
    public static int gap(int screenW) {
        return Math.max(STEP, (int) Math.round(screenW * GAP_FRACTION));
    }

    /** Низ шапки (верхние 15 %). */
    public static int headerBottom(int screenH) {
        return (int) Math.round(screenH * HEADER_FRACTION);
    }

    /** Верх нижней панели (94 %). */
    public static int footerTop(int screenH) {
        return (int) Math.round(screenH * FOOTER_FRACTION);
    }

    /** Область контента между шапкой и нижней панелью, с полями. */
    public static Rect content(int screenW, int screenH) {
        int m = margin(screenW);
        int top = headerBottom(screenH);
        int bottom = footerTop(screenH) - gap(screenW);
        return Rect.of(m, top, Math.max(0, screenW - 2 * m), Math.max(0, bottom - top));
    }

    /** Колонки по долям {@code shares} (сумма любая) внутри {@code area} с зазором {@code gap}; последняя добирает остаток. */
    public static Rect[] columns(Rect area, int gap, double... shares) {
        int n = shares.length;
        Rect[] out = new Rect[n];
        if (n == 0) return out;
        double sum = 0;
        for (double s : shares) sum += Math.max(0, s);
        int free = Math.max(0, area.w() - gap * (n - 1));
        int x = area.x();
        for (int i = 0; i < n; i++) {
            int w = i == n - 1
                    ? area.right() - x
                    : (int) Math.round(free * (sum > 0 ? Math.max(0, shares[i]) / sum : 1.0 / n));
            out[i] = Rect.of(x, area.y(), Math.max(0, w), area.h());
            x += w + gap;
        }
        return out;
    }

    /** Колонки шаблона А на экране. */
    public static Rect[] columnsA(int screenW, int screenH) {
        return columns(content(screenW, screenH), gap(screenW), COLUMNS_A);
    }

    /** Колонки шаблона Б на экране. */
    public static Rect[] columnsB(int screenW, int screenH) {
        return columns(content(screenW, screenH), gap(screenW), COLUMNS_B);
    }

    /**
     * Шесть якорей (свод, раздел 17): 0 — название слева сверху, 1 — центр сверху, 2 — справа сверху, 3 — «назад» слева
     * снизу, 4 — состояние по центру снизу, 5 — действие справа снизу. Точка — край блока по горизонтали и середина
     * полосы шапки/подвала по вертикали; {@code [x, y]}.
     */
    public static int[][] anchors(int screenW, int screenH) {
        int m = margin(screenW);
        int topY = m + (headerBottom(screenH) - m) / 3;
        int bottomY = footerTop(screenH) + (screenH - footerTop(screenH)) / 2;
        int cx = screenW / 2;
        return new int[][] {
            {m, topY}, {cx, topY}, {screenW - m, topY}, {m, bottomY}, {cx, bottomY}, {screenW - m, bottomY}
        };
    }

    /** Значение кратно шагу 4 (округление вниз). */
    public static int snap(int v) {
        return Math.floorDiv(v, STEP) * STEP;
    }
}
