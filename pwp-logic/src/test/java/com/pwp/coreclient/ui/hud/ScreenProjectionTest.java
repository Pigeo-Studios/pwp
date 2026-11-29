package com.pwp.coreclient.ui.hud;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ScreenProjectionTest {
    // камера смотрит вдоль -Z, вверх +Y; right = look × up = +X
    private static final float LX = 0F, LY = 0F, LZ = -1F, UX = 0F, UY = 1F, UZ = 0F;

    @Test
    void pointStraightAheadIsScreenCenter() {
        ScreenProjection p = new ScreenProjection();
        assertTrue(p.project(0, 0, -10, LX, LY, LZ, UX, UY, UZ, 70, 480, 270));
        assertEquals(240, p.x);
        assertEquals(135, p.y);
    }

    @Test
    void rightAndUpMoveMarkerRightAndUp() {
        ScreenProjection p = new ScreenProjection();
        // полуугол 45° (fov 90): tan = 1, масштаб h/2 = 135 по обеим осям → x = 240 + 0.2·135, y = 135 − 0.3·135
        p.project(2, 3, -10, LX, LY, LZ, UX, UY, UZ, 90, 480, 270);
        assertEquals(267, p.x);
        assertEquals(95, p.y);
    }

    @Test
    void behindCameraIsHidden() {
        ScreenProjection p = new ScreenProjection();
        assertFalse(p.project(0, 0, 10, LX, LY, LZ, UX, UY, UZ, 70, 480, 270));
        assertFalse(p.visible);
        assertFalse(p.project(0, 0, -0.01, LX, LY, LZ, UX, UY, UZ, 70, 480, 270));
        assertFalse(p.project(Double.NaN, 0, -5, LX, LY, LZ, UX, UY, UZ, 70, 480, 270));
    }

    @Test
    void sameAngleGivesSamePixelOffsetOnBothAxes() {
        ScreenProjection p = new ScreenProjection();
        p.project(1, 1, -10, LX, LY, LZ, UX, UY, UZ, 70, 480, 270);
        assertEquals(p.x - 240, 135 - p.y);
    }

    @Test
    void narrowScopeFovMagnifies() {
        ScreenProjection wide = new ScreenProjection();
        ScreenProjection scope = new ScreenProjection();
        wide.project(0.2, 0, -10, LX, LY, LZ, UX, UY, UZ, 70, 480, 270);
        scope.project(0.2, 0, -10, LX, LY, LZ, UX, UY, UZ, 10, 480, 270);
        assertTrue(scope.x - 240 > 5 * (wide.x - 240));
    }
}
