package com.pwp.coreclient.ui.layout;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class RadialLayoutTest {
    @Test
    void manySectorsLimitedByChord() {
        // 8 пунктов, радиусы 38..100: хорда на среднем радиусе 69 при 45° ≈ 52.8 × 0.86
        int w = RadialLayout.labelWidth(69, 45, 62);
        assertTrue(w < 62 * 1.5, "старая формула давала шире сектора");
        assertEquals(45, w);
    }

    @Test
    void fewSectorsLimitedByRing() {
        assertEquals((int) Math.floor(40 * RadialLayout.RING_SPAN), RadialLayout.labelWidth(100, 180, 40));
        assertEquals((int) Math.floor(40 * RadialLayout.RING_SPAN), RadialLayout.labelWidth(100, 120, 40));
    }

    @Test
    void outerGrowsUntilLabelFits() {
        float r = RadialLayout.outerFor(70, 45, 0.38, 64, 400);
        double mid = r * (1 + 0.38) / 2;
        assertTrue(RadialLayout.labelWidth(mid, 45, r * (1 - 0.38)) >= 69);
        assertEquals(64F, RadialLayout.outerFor(10, 45, 0.38, 64, 400));
        assertEquals(150F, RadialLayout.outerFor(1000, 45, 0.38, 64, 150));
    }

    @Test
    void needCoversLongestWord() {
        assertEquals(50, RadialLayout.need(60, 50, 2));
        assertEquals(40, RadialLayout.need(80, 20, 2));
    }

    @Test
    void sideSectorLabelStaysInsideRing() {
        // 6 пунктов, кольцо 38..100: боковой сектор (90°) — текст поперёк кольца, не шире его толщины
        int side = RadialLayout.labelWidthAt(69, 60, 62, 90, 30);
        assertTrue(side <= 62 * RadialLayout.RING_USE, "не вылезает за кромку кольца");
        // верхний сектор — по хорде на внутреннем краю блока, уже прежней ширины по среднему радиусу
        int top = RadialLayout.labelWidthAt(69, 60, 62, 0, 30);
        assertTrue(top <= RadialLayout.labelWidth(69, 60, 62));
        // диагональ: углы блока внутри и хорды, и кольца
        int diag = RadialLayout.labelWidthAt(69, 60, 62, 45, 30);
        double c = Math.cos(Math.toRadians(45));
        assertTrue(diag * c + 30 * c <= 62 * RadialLayout.RING_USE + 1);
        // кольцо под подпись шириной 57 — растёт
        assertTrue(RadialLayout.outerForRing(57, 0.38, 64, 400) * (1 - 0.38) * RadialLayout.RING_USE >= 57);
    }

    @Test
    void outerForLabelCountsBlockHeight() {
        // 6 пунктов, сектор на 60°, подпись «Логистика» ~54 px под иконкой и двумя строками (блок 48 px)
        float ringOnly = RadialLayout.outerForRing(54, 0.38, 64, 400);
        float withBlock = RadialLayout.outerForLabel(54, 60, 60, 48, 0.38, 64, 400);
        assertTrue(withBlock > ringOnly, "высота блока требует кольца больше");
        double mid = withBlock * (1 + 0.38) / 2;
        assertTrue(RadialLayout.labelWidthAt(mid, 60, withBlock * (1 - 0.38), 60, 48) >= 54, "слово влезает целиком");
        // предел соблюдается, короткое слово — минимум
        assertEquals(120F, RadialLayout.outerForLabel(500, 60, 60, 48, 0.38, 64, 120));
        assertEquals(64F, RadialLayout.outerForLabel(10, 60, 0, 20, 0.38, 64, 400));
    }
}
