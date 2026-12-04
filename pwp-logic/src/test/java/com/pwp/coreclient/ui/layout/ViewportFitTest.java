package com.pwp.coreclient.ui.layout;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ViewportFitTest {
    @Test
    void partialRowsAreNotInside() {
        // меню K, 02.12: строка «Марксман» на нижнем краю срезалась шапкой «Снаряжение»
        assertTrue(ViewportFit.fullyInside(100, 126, 100, 200));
        assertFalse(ViewportFit.fullyInside(190, 216, 100, 200), "нижняя строка торчит — не рисуем");
        assertFalse(ViewportFit.fullyInside(90, 116, 100, 200), "верхняя ушла под край — не рисуем");
    }

    @Test
    void snapsToLastWholeRow() {
        // «Меню PWP»: ряды карточек по 50 с зазором 8 — область 400 режется на ряде; берём 398 (нижняя граница 7-го)
        int[] bottoms = {50, 108, 166, 224, 282, 340, 398, 456};
        assertEquals(398, ViewportFit.snapHeight(bottoms, 0, 400));
        assertEquals(340, ViewportFit.snapHeight(bottoms, 0, 397));
        // ни одна строка не влезает — вся высота
        assertEquals(30, ViewportFit.snapHeight(bottoms, 0, 30));
    }
}
