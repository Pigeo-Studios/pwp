package com.pwp.coreclient.ui.layout;

import java.util.ArrayList;
import java.util.List;

/**
 * Сетка выбора роли на экране K — ряды-группы как у Squad (SQUAD_KIT_MENU.md §3, кадр A_0820_deploy_zoom): в начале
 * ряда значок-заголовок группы, дальше квадраты ролей с воздухом между ними; между группами — тонкий разделитель
 * во всю ширину. Группа длиннее ряда переносится под себя (под заголовком пусто), разделитель — только после группы.
 *
 * <p>Размеры — от высоты экрана: значок ≈ 3,3 % высоты (Squad: ≈ 35 px на 1080p), только 16/24/32 px — целая доля
 * текстуры 32 px (без «грязного» масштаба); ячейка = значок + поле, зазор ≈ 0,3 значка.
 */
public final class RoleGridLayout {
    private RoleGridLayout() {}

    /** Доля высоты экрана под значок роли. */
    public static final double ICON_SHARE = 0.033;

    /**
     * Размеры сетки.
     *
     * @param icon значок роли (16/24/32)
     * @param cell квадрат ячейки (подложка выбранной/недоступной)
     * @param gap зазор между ячейками в ряду и между рядами одной группы
     * @param groupGap промежуток между группами (посередине — линия 1 px)
     */
    public record Metrics(int icon, int cell, int gap, int groupGap) {}

    /** Размеры по высоте экрана {@code screenH} (GUI-пиксели экрана K). */
    public static Metrics metrics(int screenH) {
        double want = screenH * ICON_SHARE;
        int icon = want >= 30 ? 32 : want >= 22 ? 24 : 16;
        int cell = icon + Math.max(6, icon * 3 / 8);
        int gap = Math.max(6, icon * 3 / 10);
        // между группами — заметно больше, чем между рядами одной группы: ряды читаются группами
        int groupGap = gap * 2 + 1;
        return new Metrics(icon, cell, gap, groupGap);
    }

    /**
     * Ряд-группа.
     *
     * @param index номер группы во входном массиве
     * @param header квадрат значка-заголовка (слева, по первому ряду)
     * @param top верх группы
     * @param bottom низ группы (низ последнего ряда)
     * @param separatorY строка разделителя под группой; -1 — у последней группы
     */
    public record Group(int index, Rect header, int top, int bottom, int separatorY) {}

    /**
     * Ячейка роли.
     *
     * @param group номер группы
     * @param index номер роли внутри группы
     */
    public record Cell(int group, int index, Rect rect) {}

    public record Result(Metrics metrics, int perRow, List<Group> groups, List<Cell> cells, int contentH) {}

    /** Ролей в ряду при ширине {@code w}: первая колонка — заголовок группы. */
    public static int perRow(int w, Metrics m) {
        int free = w - m.cell() - m.gap();
        return Math.max(1, (free + m.gap()) / (m.cell() + m.gap()));
    }

    /**
     * Раскладка.
     *
     * @param x левый край
     * @param y верх (с учётом прокрутки)
     * @param w ширина
     * @param sizes число ролей в каждой группе (пустые группы пропускаются)
     */
    public static Result compute(int x, int y, int w, int[] sizes, Metrics m) {
        int per = perRow(w, m);
        List<Group> groups = new ArrayList<>();
        List<Cell> cells = new ArrayList<>();
        int top = y;
        int cy = y;
        int lastIdx = -1;
        for (int gi = 0; gi < sizes.length; gi++) if (sizes[gi] > 0) lastIdx = gi;
        int x0 = x + m.cell() + m.gap();
        for (int gi = 0; gi < sizes.length; gi++) {
            int n = sizes[gi];
            if (n <= 0) continue;
            int rows = (n + per - 1) / per;
            for (int i = 0; i < n; i++) {
                int cx = x0 + (i % per) * (m.cell() + m.gap());
                int ry = cy + (i / per) * (m.cell() + m.gap());
                cells.add(new Cell(gi, i, Rect.of(cx, ry, m.cell(), m.cell())));
            }
            int bottom = cy + rows * m.cell() + (rows - 1) * m.gap();
            boolean last = gi == lastIdx;
            int sep = last ? -1 : bottom + m.groupGap() / 2;
            groups.add(new Group(gi, Rect.of(x, cy, m.cell(), m.cell()), cy, bottom, sep));
            cy = last ? bottom : bottom + m.groupGap();
        }
        return new Result(m, per, groups, cells, Math.max(0, cy - top));
    }

    /** Высота сетки (для раскладки колонки ролей). */
    public static int height(int w, int[] sizes, Metrics m) {
        return compute(0, 0, w, sizes, m).contentH();
    }

    /** Самый мелкий значок — крайний случай (окно 854 × 480: колонка ролей ≈ 58 px под четыре ряда). */
    public static final int ICON_MIN = 12;

    /** Промежуток между группами в тесноте: линия 1 px и по пикселю воздуха с каждой стороны. */
    public static final int GROUP_GAP_TIGHT = 3;

    /**
     * Размеры, при которых все группы видны без прокрутки (живая игра 03.12, 1600 × 900: «Специалисты» уехали под
     * прокрутку, «Гренадёр» переносился на вторую строку). Порядок предпочтений:
     *
     * <ol>
     *   <li>значок ≥ 16, каждая группа — один ряд, всё в высоте {@code maxH};
     *   <li>значок ≥ 16, длинные группы переносятся, всё в высоте;
     *   <li>значок {@link #ICON_MIN}, группа — один ряд; затем с переносом;
     *   <li>ничего не влезло — самые мелкие размеры (дальше — прокрутка).
     * </ol>
     *
     * Внутри шага — крупнее значок, больше воздуха (поле ячейки и зазор), шире промежуток между группами.
     *
     * @param w ширина сетки
     * @param maxH высота, доступная сетке
     * @param sizes ролей в группах
     * @param screenH высота экрана (желаемый размер — {@link #metrics})
     */
    public static Metrics fit(int w, int maxH, int[] sizes, int screenH) {
        return fit(w, maxH, maxH, sizes, screenH);
    }

    /**
     * То же с двумя высотами: сначала «как задумано» (значок ≥ 16, группа — один ряд) в {@code preferredH} — так
     * соседям колонки (точкам спавна) остаётся их обычное место; не вышло — все шаги в {@code maxH}.
     */
    public static Metrics fit(int w, int preferredH, int maxH, int[] sizes, int screenH) {
        Metrics base = metrics(screenH);
        int longest = 0;
        for (int s : sizes) longest = Math.max(longest, s);
        List<Metrics> big = candidates(base, false);
        List<Metrics> small = candidates(base, true);
        Metrics best = first(big, w, Math.min(preferredH, maxH), sizes, longest, true);
        if (best != null) return best;
        for (List<Metrics> list : List.of(big, small)) {
            for (boolean oneRow : new boolean[] {true, false}) {
                Metrics m = first(list, w, maxH, sizes, longest, oneRow);
                if (m != null) return m;
            }
        }
        return small.get(small.size() - 1);
    }

    /** Первый кандидат, что влезает в высоту (и, если {@code oneRow}, кладёт каждую группу в один ряд). */
    private static Metrics first(List<Metrics> list, int w, int maxH, int[] sizes, int longest, boolean oneRow) {
        for (Metrics m : list) {
            if (oneRow && perRow(w, m) < longest) continue;
            if (height(w, sizes, m) <= maxH) return m;
        }
        return null;
    }

    /** Кандидаты от крупных к мелким: значок, воздух (поле + зазор), промежуток между группами. */
    private static List<Metrics> candidates(Metrics base, boolean small) {
        List<Metrics> out = new ArrayList<>();
        // места вдоволь — ровно желаемые размеры
        if (!small) out.add(base);
        int[] icons = small ? new int[] {ICON_MIN} : new int[] {32, 24, 16};
        for (boolean tight : new boolean[] {false, true}) {
            for (int icon : icons) {
                if (icon > base.icon()) continue;
                int top = icon == base.icon()
                        ? base.cell() - base.icon() + base.gap()
                        : Math.max(6, icon * 3 / 8) + Math.max(6, icon * 3 / 10);
                for (int air = top; air >= 2; air--) {
                    // поле ячейки — меньшая часть воздуха (подложка выбранной плотнее к значку), зазор — большая
                    int pad = air * 2 / 5;
                    int gap = air - pad;
                    int groupGap = tight ? GROUP_GAP_TIGHT : 2 * gap + 1;
                    out.add(new Metrics(icon, icon + pad, gap, groupGap));
                }
            }
        }
        return out;
    }
}
