package com.pwp.coreclient.ui.layout;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class TabFitTest {
    private static final int[] RU = {36, 42, 42}; // «ДЕПЛОЙ», «КОМАНДЫ», «ПРАВИЛА»

    @Test
    void wideWhenRoomy() {
        TabFit.Fit f = TabFit.nav(RU, 400, 90, 16, 8, 4);
        assertArrayEquals(new int[] {90, 90, 90}, f.widths());
        assertEquals(286, f.total());
        assertTrue(f.fits());
    }

    @Test
    void tightInNarrowColumn() {
        // колонка витрины 238: 90 × 3 + 16 = 286 не влезает → по подписи (52 + 58 + 58 + 16 = 184)
        TabFit.Fit f = TabFit.nav(RU, 238, 90, 16, 8, 4);
        assertArrayEquals(new int[] {52, 58, 58}, f.widths());
        assertEquals(8, f.gap());
        assertTrue(f.total() <= 238);
    }

    @Test
    void gapShrinksThenGivesUp() {
        TabFit.Fit f = TabFit.nav(RU, 176, 90, 16, 8, 4);
        assertEquals(4, f.gap());
        assertTrue(f.fits());
        assertFalse(TabFit.nav(RU, 150, 90, 16, 8, 4).fits());
    }
}
