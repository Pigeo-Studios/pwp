package com.pigeostudios.pwp.warfare.map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

class LabelPlacerTest {
    private static boolean overlap(LabelPlacer.Spot a, LabelPlacer.Spot b, int w, int h) {
        return a.x() < b.x() + w && a.x() + w > b.x() && a.y() < b.y() + h && a.y() + h > b.y();
    }

    @Test
    void firstLabelGoesBelowThenNeighbourMovesAside() {
        LabelPlacer p = new LabelPlacer();
        p.reset(0, 0, 400, 300);
        LabelPlacer.Spot a = p.place(200, 150, 6, 40, 9, 2);
        assertEquals(LabelPlacer.Side.BELOW, a.side());
        assertEquals(new LabelPlacer.Spot(180, 158, LabelPlacer.Side.BELOW), a);
        // соседняя точка в 4 px: снизу занято — встаёт сверху
        LabelPlacer.Spot b = p.place(204, 150, 6, 40, 9, 2);
        assertEquals(LabelPlacer.Side.ABOVE, b.side());
        assertFalse(overlap(a, b, 40, 9));
    }

    @Test
    void neverOverlapsEvenInDenseCluster() {
        Random r = new Random(42);
        LabelPlacer p = new LabelPlacer();
        p.reset(0, 0, 300, 200);
        List<LabelPlacer.Spot> placed = new ArrayList<>();
        for (int i = 0; i < 200; i++) {
            LabelPlacer.Spot s = p.place(140 + r.nextInt(20), 90 + r.nextInt(20), 3, 30, 6, 1);
            if (s != null) placed.add(s);
        }
        for (int i = 0; i < placed.size(); i++) {
            for (int j = i + 1; j < placed.size(); j++) {
                assertFalse(overlap(placed.get(i), placed.get(j), 30, 6), i + " / " + j);
            }
            LabelPlacer.Spot s = placed.get(i);
            assertFalse(s.x() < 0 || s.y() < 0 || s.x() + 30 > 300 || s.y() + 6 > 200, "за краем карты");
        }
        // 200 подписей в клочке 20×20 не влезут — часть скрыта, а не наложена
        assertFalse(placed.size() == 200);
    }

    @Test
    void customOrderPutsNickAbove() {
        LabelPlacer p = new LabelPlacer();
        p.reset(0, 0, 100, 100);
        LabelPlacer.Spot s = p.place(50, 50, 3, 20, 6, 1, LabelPlacer.ABOVE_FIRST);
        assertEquals(LabelPlacer.Side.ABOVE, s.side());
        assertEquals(50 - 3 - 1 - 6, s.y());
    }

    @Test
    void respectsBlockedIconsAndMapEdges() {
        LabelPlacer p = new LabelPlacer();
        p.reset(0, 0, 100, 100);
        p.block(40, 52, 20, 20); // иконка под якорем
        LabelPlacer.Spot s = p.place(50, 45, 5, 20, 8, 2);
        assertNotNull(s);
        assertEquals(LabelPlacer.Side.ABOVE, s.side());
        // у самого края слева и снизу — уходит вправо/вверх, но не за край
        LabelPlacer.Spot edge = p.place(2, 90, 1, 20, 8, 1);
        assertNotNull(edge);
        assertEquals(LabelPlacer.Side.RIGHT, edge.side());
        // в самом углу места нет ни с одной стороны — подпись скрыта, а не вылезла за край
        assertNull(p.place(2, 98, 1, 20, 8, 1));
        assertFalse(edge.x() < 0 || edge.y() + 8 > 100);
        // подпись шире карты — места нет
        assertNull(p.place(50, 50, 1, 200, 8, 1));
    }

    @Test
    void orderRangeOnCapturePointFindsPlaceFurtherOut() {
        // приказ стоит на точке захвата: кольцо точки (r 11 + 2) и подпись «Центральная площадь — следующая» справа
        LabelPlacer p = new LabelPlacer();
        p.reset(0, 0, 400, 300);
        int ax = 200, ay = 150;
        p.block(ax - 13, ay - 13, 26, 26);
        p.block(ax + 14, ay - 5, 160, 11);
        p.block(ax - 6, ay - 6, 12, 12); // значок приказа
        assertNull(p.place(ax, ay, 6, 22, 7, 1), "у значка места нет — раньше дальномер пропадал");
        LabelPlacer.Spot s = p.placeNear(ax, ay, 6, 22, 7, 1, LabelPlacer.DEFAULT_ORDER, 6 + 4 * 7);
        assertNotNull(s);
        assertEquals(LabelPlacer.Side.BELOW, s.side(), "ближайшее свободное — под кольцом точки");
        assertFalse(intersects(s.x(), s.y(), 22, 7, ax - 13, ay - 13, 26, 26));
        assertFalse(intersects(s.x(), s.y(), 22, 7, ax + 14, ay - 5, 160, 11));
        assertTrue(s.y() - ay <= 6 + 4 * 7 + 1 + 7, "не дальше предела");
        // свободное место у значка — как place, без сдвига
        LabelPlacer q = new LabelPlacer();
        q.reset(0, 0, 400, 300);
        assertEquals(
                ay + 6 + 1,
                q.placeNear(ax, ay, 6, 22, 7, 1, LabelPlacer.DEFAULT_ORDER, 40).y());
    }

    @Test
    void rangeAtMapEdgeShiftsInside() {
        // боковая карта: приказ у левого края — подпись шире, чем место слева от центра значка
        LabelPlacer p = new LabelPlacer();
        p.reset(100, 50, 200, 200);
        int ax = 104, ay = 150;
        p.block(ax - 6, ay - 6, 12, 12);
        p.block(ax + 7, ay - 6, 40, 12); // справа — подпись точки
        assertNull(p.place(ax, ay, 6, 30, 7, 1), "все места за краем или заняты — раньше дальномер пропадал");
        LabelPlacer.Spot s = p.placeNear(ax, ay, 6, 30, 7, 1, LabelPlacer.DEFAULT_ORDER, 34);
        assertNotNull(s);
        assertTrue(s.x() >= 100 && s.x() + 30 <= 300 && s.y() >= 50 && s.y() + 7 <= 250, "внутри карты");
        assertFalse(intersects(s.x(), s.y(), 30, 7, ax - 6, ay - 6, 12, 12));
        assertFalse(intersects(s.x(), s.y(), 30, 7, ax + 7, ay - 6, 40, 12));
        assertEquals(LabelPlacer.Side.BELOW, s.side());
        assertEquals(100, s.x(), "сдвинута к краю, а не выкинута");
        // подпись шире карты — места нет и со сдвигом
        assertNull(p.placeNear(ax, ay, 6, 300, 7, 1, LabelPlacer.DEFAULT_ORDER, 34));
    }

    private static boolean intersects(int x, int y, int w, int h, int bx, int by, int bw, int bh) {
        return x < bx + bw && x + w > bx && y < by + bh && y + h > by;
    }
}
