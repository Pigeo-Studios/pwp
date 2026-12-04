package com.pwp.coreclient.ui.layout;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class RoleGridLayoutTest {
    /** Стандартные роли PWP по рядам Squad: командные и экипажи 6 · прямой бой 4 · огн. поддержка 5 · специалисты 4. */
    private static final int[] PWP = {6, 4, 5, 4};

    @Test
    void iconSnapsToWholeTextureShares() {
        assertEquals(16, RoleGridLayout.metrics(240).icon()); // 854×480, GUI 2
        assertEquals(16, RoleGridLayout.metrics(540).icon()); // 1080p, GUI 2
        assertEquals(24, RoleGridLayout.metrics(720).icon()); // 1440p
        assertEquals(32, RoleGridLayout.metrics(1080).icon()); // 4K, GUI 2
        for (int h : new int[] {240, 360, 540, 720, 1080}) {
            RoleGridLayout.Metrics m = RoleGridLayout.metrics(h);
            assertTrue(m.cell() > m.icon(), "поле вокруг значка");
            assertTrue(m.gap() * 10 >= m.icon() * 3 - 9, "воздух между значками ≈ 0,3 значка");
            assertTrue(m.groupGap() > m.gap(), "между группами шире, чем между рядами группы");
        }
    }

    @Test
    void eachGroupStartsWithHeaderAndCellsDoNotOverlap() {
        for (int h : new int[] {240, 540, 1080}) {
            RoleGridLayout.Metrics m = RoleGridLayout.metrics(h);
            for (int w : new int[] {70, 120, 190, 400}) {
                RoleGridLayout.Result r = RoleGridLayout.compute(10, 20, w, PWP, m);
                assertEquals(4, r.groups().size());
                assertEquals(19, r.cells().size());
                List<RoleGridLayout.Cell> cells = r.cells();
                for (int i = 0; i < cells.size(); i++) {
                    Rect a = cells.get(i).rect();
                    assertTrue(a.x() >= 10 + m.cell() + m.gap(), "роли правее колонки заголовков");
                    for (RoleGridLayout.Group g : r.groups()) assertFalse(a.intersects(g.header()));
                    for (int j = i + 1; j < cells.size(); j++)
                        assertFalse(a.intersects(cells.get(j).rect()));
                    if (r.perRow() > 1 || w >= m.cell() * 2 + m.gap())
                        assertTrue(a.right() <= 10 + Math.max(w, 2 * m.cell() + m.gap()), "в ширине колонки");
                }
            }
        }
    }

    @Test
    void separatorsSitBetweenGroupsOnly() {
        RoleGridLayout.Metrics m = RoleGridLayout.metrics(540);
        RoleGridLayout.Result r = RoleGridLayout.compute(0, 0, 400, PWP, m);
        List<RoleGridLayout.Group> gs = r.groups();
        for (int i = 0; i < gs.size(); i++) {
            RoleGridLayout.Group g = gs.get(i);
            if (i == gs.size() - 1) {
                assertEquals(-1, g.separatorY(), "под последней группой линии нет");
                assertEquals(r.contentH(), g.bottom());
            } else {
                assertTrue(g.separatorY() > g.bottom());
                assertTrue(g.separatorY() < gs.get(i + 1).top());
                // линия не касается ячеек ни сверху, ни снизу
                assertTrue(g.separatorY() - g.bottom() >= m.gap());
                assertTrue(gs.get(i + 1).top() - g.separatorY() >= m.gap());
            }
        }
    }

    @Test
    void wideColumnKeepsOneRowPerGroupLikeSquad() {
        // колонка ролей 1080p GUI 2 ≈ 190 px: каждая группа PWP — один ряд, как четыре ряда Squad
        RoleGridLayout.Metrics m = RoleGridLayout.metrics(540);
        RoleGridLayout.Result r = RoleGridLayout.compute(0, 0, 190, PWP, m);
        assertEquals(6, r.perRow());
        for (RoleGridLayout.Group g : r.groups()) assertEquals(m.cell(), g.bottom() - g.top());
        assertEquals(4 * m.cell() + 3 * m.groupGap(), r.contentH());
    }

    @Test
    void longGroupWrapsUnderItselfWithoutHeader() {
        RoleGridLayout.Metrics m = RoleGridLayout.metrics(540);
        RoleGridLayout.Result r = RoleGridLayout.compute(0, 0, 100, new int[] {5, 2}, m);
        int per = r.perRow();
        assertTrue(per < 5);
        RoleGridLayout.Group first = r.groups().get(0);
        int rows = (5 + per - 1) / per;
        assertEquals(rows * m.cell() + (rows - 1) * m.gap(), first.bottom() - first.top());
        assertEquals(r.groups().get(1).top(), first.bottom() + m.groupGap());
    }

    @Test
    void emptyGroupsSkippedAndHeightMatches() {
        RoleGridLayout.Metrics m = RoleGridLayout.metrics(540);
        int[] sizes = {0, 3, 0, 2, 0};
        RoleGridLayout.Result r = RoleGridLayout.compute(0, 0, 190, sizes, m);
        assertEquals(2, r.groups().size());
        assertEquals(-1, r.groups().get(1).separatorY());
        assertEquals(r.contentH(), RoleGridLayout.height(190, sizes, m));
        assertEquals(0, RoleGridLayout.height(190, new int[] {0, 0}, m));
    }
}
