package com.pwp.coreclient.ui.layout;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class DenseScaleTest {
    @Test
    void fullHdCapsAtTwo() {
        // 1080p, обычный GUI 3 (или авто 4) — плотный экран рисуется в GUI 2
        assertEquals(2.0, DenseScale.target(3.0, 1920, 1080));
        assertEquals(2.0, DenseScale.target(4.0, 1920, 1080));
    }

    @Test
    void neverAboveNormal() {
        // игрок выбрал GUI 1 или ползунок «Размер экранов PWP» уже ужал — не увеличиваем
        assertEquals(1.0, DenseScale.target(1.0, 1920, 1080));
        assertEquals(1.5, DenseScale.target(1.5, 1920, 1080));
    }

    @Test
    void minimumWindowStaysAtGuiTwo() {
        // 854×480 — минимальное окно свода при GUI 2 (427×240); раньше уходило в GUI 1 и текст был ×0,5 (02.12)
        assertEquals(2.0, DenseScale.target(2.0, 854, 480));
        assertEquals(2.0, DenseScale.target(4.0, 854, 480));
        assertEquals(2.0, DenseScale.target(3.0, 1280, 720));
    }

    @Test
    void smallerThanMinimumFallsToOne() {
        // 800×450: при GUI 2 было бы 400×225 — меньше минимума, плотный экран идёт в GUI 1
        assertEquals(1.0, DenseScale.target(2.0, 800, 450));
    }

    @Test
    void brokenInputIsOne() {
        assertEquals(1.0, DenseScale.target(Double.NaN, 1920, 1080));
        assertEquals(1.0, DenseScale.target(0, 1920, 1080));
        assertEquals(1.0, DenseScale.target(3.0, 100, 100));
    }
}
