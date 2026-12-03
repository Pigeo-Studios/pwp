package com.pwp.coreclient.ui.layout;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class RoleCardFitTest {
    // блоки карточки: 0 значок роли, 1 название, 2 силуэт ствола, 3 имя ствола, 4 снаряжение, 5 цена
    private static final int[] H = {16, 10, 32, 10, 16, 18};
    private static final int[] W = {16, 60, 64, 70, 90, 40};
    private static final int[] DROP = {4, 0, 3, 2};

    @Test
    void bigCircleKeepsEverything() {
        boolean[] keep = RoleCardFit.choose(200, 90F, 2, H, W, DROP);
        assertArrayEquals(new boolean[] {true, true, true, true, true, true}, keep);
        assertTrue(RoleCardFit.fits(200, 90F, 2, H, W, keep));
    }

    @Test
    void smallCircleDropsSecondaryFirstAndKeepsNameAndCost() {
        // 854×480 GUI 2: радиус текста ≈ 40
        boolean[] keep = RoleCardFit.choose(120, 40F, 2, H, W, DROP);
        assertTrue(keep[1], "название остаётся");
        assertTrue(keep[5], "цена остаётся");
        assertFalse(keep[4], "ряд снаряжения уходит первым");
        assertTrue(RoleCardFit.fits(120, 40F, 2, H, W, keep));
    }

    @Test
    void dropsInGivenOrderOnly() {
        // круг, где хватает места без одного ряда снаряжения: убран только он
        int total = 16 + 10 + 32 + 10 + 18 + 4 * 2;
        float inner = total / 2F + 1;
        boolean[] keep = RoleCardFit.choose(0, inner, 2, H, new int[] {1, 1, 1, 1, 1, 1}, DROP);
        assertArrayEquals(new boolean[] {true, true, true, true, false, true}, keep);
    }

    @Test
    void absentBlocksStayAbsentAndRequiredNeverDropped() {
        int[] h = {0, 10, 0, 0, 0, 18};
        boolean[] keep = RoleCardFit.choose(0, 5F, 2, h, W, DROP);
        assertArrayEquals(new boolean[] {false, true, false, false, false, true}, keep);
        assertFalse(RoleCardFit.fits(0, 5F, 2, h, W, keep));
    }
}
