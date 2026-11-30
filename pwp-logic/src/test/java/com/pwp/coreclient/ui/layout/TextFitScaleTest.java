package com.pwp.coreclient.ui.layout;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class TextFitScaleTest {
    @Test
    void fitsAsIs() {
        assertEquals(1F, TextFit.fitScale(300, 515));
        assertEquals(1F, TextFit.fitScale(0, 100));
    }

    @Test
    void titleShrinksToScreen() {
        // «ВРАЖЕСКАЯ ОСНОВНАЯ БАЗА»: 23 символа × 6 px × 4 = 552 px при GUI 3 окна 1594 (531 − 16 = 515)
        float k = TextFit.fitScale(552, 515);
        assertTrue(k < 1F);
        assertTrue(552 * k <= 515.01F);
    }

    @Test
    void neverBelowMinimum() {
        assertEquals(TextFit.MIN_SCALE, TextFit.fitScale(10_000, 100));
        assertEquals(TextFit.MIN_SCALE, TextFit.fitScale(100, -5));
    }
}
