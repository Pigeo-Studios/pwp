package com.pigeostudios.pwp.warfare.director;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ShellCamTest {
    private static final double[] EAST = {1, 0, 0};

    @Test
    void alphaIsHalfAfterHalfLife() {
        assertEquals(0.5, ShellCam.alpha(1), 1e-9);
        double a = ShellCam.alpha(4);
        assertEquals(0.5, Math.pow(1 - a, 4), 1e-9);
        assertEquals(1, ShellCam.alpha(0), 1e-9);
    }

    @Test
    void chaseSitsBehindAboveAndLooksAhead() {
        double[] right = ShellCam.right(EAST, EAST);
        double[] c = ShellCam.chase(100, 70, 0, EAST, right, 6, 2, 0, 20);
        assertArrayEquals(new double[] {94, 72, 0, 120, 70, 0}, c, 1e-9);
    }

    @Test
    void sidePlusIsRightOfTravel() {
        // летит на +Z (курс 0, лицом на юг): правая рука — на −X
        double[] south = {0, 0, 1};
        double[] right = ShellCam.right(south, EAST);
        assertArrayEquals(new double[] {-1, 0, 0}, right, 1e-9);
        double[] c = ShellCam.chase(0, 0, 0, south, right, 5, 0, 3, 0);
        assertEquals(-3, c[0], 1e-9);
        assertEquals(-5, c[2], 1e-9);
    }

    @Test
    void verticalFlightUsesFallbackRight() {
        double[] up = {0, 1, 0};
        assertArrayEquals(EAST, ShellCam.right(up, EAST), 1e-9);
    }

    @Test
    void smoothDirStaysUnitAndConverges() {
        double[] dir = EAST.clone();
        double[] target = ShellCam.unit(0, -1, 1);
        double a = ShellCam.alpha(3);
        for (int i = 0; i < 60; i++) {
            dir = ShellCam.smoothDir(dir, target, a);
            double len = Math.sqrt(dir[0] * dir[0] + dir[1] * dir[1] + dir[2] * dir[2]);
            assertEquals(1, len, 1e-9);
        }
        assertArrayEquals(target, dir, 1e-3);
        assertArrayEquals(EAST, ShellCam.smoothDir(EAST, null, a), 1e-9);
        assertArrayEquals(EAST, ShellCam.smoothDir(null, EAST, a), 1e-9);
        assertArrayEquals(new double[] {-1, 0, 0}, ShellCam.smoothDir(EAST, new double[] {-1, 0, 0}, 0.5), 1e-9);
        assertNull(ShellCam.unit(0, 0, 0));
    }

    @Test
    void pullbackStartsAtCameraAndEndsBackAndUp() {
        double[] start = ShellCam.pullback(10, 70, 0, 20, 0, 0, 2.5, 6, 3);
        assertArrayEquals(new double[] {10, 70, 0}, start, 1e-9);
        double[] end = ShellCam.pullback(10, 70, 0, 20, 0, 2.5, 2.5, 6, 3);
        assertArrayEquals(new double[] {4, 73, 0}, end, 1e-9);
        double prev = 10;
        for (double t = 0.1; t <= 2.5; t += 0.1) {
            double x = ShellCam.pullback(10, 70, 0, 20, 0, t, 2.5, 6, 3)[0];
            assertTrue(x <= prev + 1e-9, "отъезд только назад");
            prev = x;
        }
    }

    @Test
    void easeEnds() {
        assertEquals(0, ShellCam.ease(-1), 1e-9);
        assertEquals(1, ShellCam.ease(2), 1e-9);
        assertEquals(0.5, ShellCam.ease(0.5), 1e-9);
    }

    @Test
    void lookAndHeading() {
        CameraPath.Pose p = ShellCam.look(0, 10, 0, 0, 0, 10);
        assertEquals(0, p.yaw(), 1e-4);
        assertEquals(45, p.pitch(), 1e-4);
        assertEquals(-90, ShellCam.heading(1, 0), 1e-4);
        assertTrue(Float.isNaN(ShellCam.heading(0, 0)));
    }

    @Test
    void bankAndNoseAreClamped() {
        assertEquals(20, ShellCam.bank(200, 0.25, 20), 1e-6);
        assertEquals(-5, ShellCam.bank(-20, 0.25, 20), 1e-6);
        assertEquals(30, ShellCam.noseDown(60, 0, 30), 1e-6);
        assertTrue(ShellCam.noseDown(0, -4, 30) < 0, "торможение — нос вверх");
    }
}
