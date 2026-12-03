package com.pwp.coreclient.ui.layout;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class GridGuideTest {
    @Test
    void marginAtGui2Is14() {
        // свод, раздел 2: 1920×1080 при GUI 2 → экран 960×540, поле 14 (1,5 %)
        assertEquals(14, GridGuide.margin(960));
        assertEquals(12, GridGuide.margin(427)); // минимум 12
        assertEquals(24, GridGuide.margin(2560)); // максимум 24
    }

    @Test
    void headerAndFooterBands() {
        assertEquals(81, GridGuide.headerBottom(540));
        assertEquals(508, GridGuide.footerTop(540));
    }

    @Test
    void templateAProportions() {
        Rect[] c = GridGuide.columnsA(960, 540);
        assertEquals(3, c.length);
        Rect content = GridGuide.content(960, 540);
        int free = content.w() - 2 * GridGuide.gap(960);
        // доли 25,5 / 21,5 / 52 (± 2 единицы)
        assertTrue(Math.abs(c[0].w() - free * 25.5 / 99) <= 2);
        assertTrue(Math.abs(c[1].w() - free * 21.5 / 99) <= 2);
        // крупный объект — правее и больше
        assertTrue(c[2].w() > c[0].w() && c[2].w() > c[1].w());
        assertEquals(content.right(), c[2].right());
        assertEquals(content.x(), c[0].x());
    }

    @Test
    void templateB() {
        Rect[] c = GridGuide.columnsB(960, 540);
        assertTrue(c[0].w() > c[1].w());
        assertEquals(GridGuide.content(960, 540).right(), c[1].right());
    }

    @Test
    void anchorsSixAndMirrored() {
        int[][] a = GridGuide.anchors(960, 540);
        assertEquals(6, a.length);
        assertEquals(960 - a[0][0], a[2][0]);
        assertEquals(480, a[1][0]);
        assertTrue(a[3][1] > GridGuide.footerTop(540));
        assertTrue(a[0][1] < GridGuide.headerBottom(540));
    }

    @Test
    void snapToStep() {
        assertEquals(12, GridGuide.snap(14));
        assertEquals(-4, GridGuide.snap(-1));
        assertEquals(0, GridGuide.snap(3));
    }
}
