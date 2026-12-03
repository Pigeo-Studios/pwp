package com.pwp.coreclient.ui.layout;

/**
 * Раскладка меню меток на карте (ПКМ, {@code SquadContextMenu}) «как Squad» — UI_SPEC UI-26, SQUAD_UI.md §23, кадр
 * G_1153_map_marker_menu:
 *
 * <pre>
 *                     +----------------------+
 *                     | ▣ МЕСТО ДЛЯ ФОБА     |   список группы — над её значком, по левому краю значка
 *                     | ▣ ПАТРОНЫ            |   (не влез сверху — под рядом; у края — прижат к полю)
 *                     +----------------------+
 *   [командир][отряды][приказы][запросы]  (•)  [стрелка][пехота][техника][воздух][постройки]
 *    жёлтые           зелёные  жёлтые    точка  красные — враг
 * </pre>
 *
 * Первый уровень — ряд значков без подписей, встаёт на точку клика (середина ряда — сама точка: корзина удаления или
 * маркер); слова появляются только во втором уровне (значок + капс).
 */
public final class MarkerMenuLayout {
    private MarkerMenuLayout() {}

    /** Поле от края экрана. */
    public static final int EDGE = 4;
    /** Зазор между значками ряда и между рядом и списком. */
    public static final int GAP = 2;

    /** Сторона значка первого уровня: Squad ≈ 5 % высоты кадра, в пределах 16–24 px GUI. */
    public static int tile(int screenH) {
        return Math.max(16, Math.min(24, (int) Math.round(screenH * 0.045)));
    }

    /** Высота строки списка: Squad ≈ 4 % высоты, не ниже строки шрифта с полями (14). */
    public static int listRow(int screenH) {
        return Math.max(14, Math.min(20, (int) Math.round(screenH * 0.04)));
    }

    /**
     * Ряд значков.
     *
     * @param tiles значки слева направо; {@code center} — индекс значка-точки (корзина/маркер)
     * @param row прямоугольник всего ряда
     */
    public record Row(Rect row, Rect[] tiles, int center) {
        public Rect tile(int i) {
            return tiles[i];
        }
    }

    /**
     * @param left значков слева от точки (командир, отряды, приказы, запросы)
     * @param right значков справа (враг)
     */
    public static Row row(int w, int h, int clickX, int clickY, int left, int right) {
        int t = tile(h);
        int n = left + 1 + right;
        int rowW = n * t + (n - 1) * GAP;
        // середина значка-точки — на клике
        int x = clickX - (left * (t + GAP) + t / 2);
        int y = clickY - t / 2;
        x = Math.max(EDGE, Math.min(x, w - EDGE - rowW));
        y = Math.max(EDGE, Math.min(y, h - EDGE - t));
        Rect[] tiles = new Rect[n];
        for (int i = 0; i < n; i++) tiles[i] = Rect.of(x + i * (t + GAP), y, t, t);
        return new Row(Rect.of(x, y, rowW, t), tiles, left);
    }

    /**
     * Список второго уровня у значка {@code anchor}: над ним по левому краю (G_1153); сверху не влез — под рядом; у
     * правого края — сдвинут влево, но целиком на экране. Список не ложится на ряд значков, если экран позволяет.
     */
    public static Rect popup(Row row, int anchor, int listW, int listH, int w, int h) {
        Rect a = row.tile(anchor);
        int lw = Math.min(listW, w - 2 * EDGE);
        int x = Math.max(EDGE, Math.min(a.x(), w - EDGE - lw));
        int above = row.row().y() - GAP - listH;
        int below = row.row().bottom() + GAP;
        int y;
        if (above >= EDGE) y = above;
        else if (below + listH <= h - EDGE) y = below;
        else {
            // нигде целиком: туда, где места больше, и прижать к полю
            boolean up = row.row().y() - EDGE >= h - EDGE - row.row().bottom();
            y = up ? EDGE : Math.max(EDGE, h - EDGE - listH);
        }
        return Rect.of(x, y, lw, listH);
    }

    /** Сколько строк списка помещается над или под рядом (длинный список режется прокруткой, не экраном). */
    public static int maxRows(Row row, int h) {
        int room = Math.max(row.row().y() - GAP - EDGE, h - EDGE - row.row().bottom() - GAP);
        return Math.max(1, room / listRow(h));
    }
}
