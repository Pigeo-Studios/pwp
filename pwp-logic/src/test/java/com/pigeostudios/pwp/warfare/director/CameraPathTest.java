package com.pigeostudios.pwp.warfare.director;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class CameraPathTest {
    private static double[] p(double x, double y, double z) {
        return new double[] {x, y, z};
    }

    @Test
    void straightLineHasExactLengthAndEvenSpacing() {
        SplinePath line = new SplinePath(List.of(p(0, 0, 0), p(10, 0, 0), p(30, 0, 0)));
        assertEquals(30, line.length(), 0.05);
        assertEquals(15, line.at(15)[0], 0.05);
        assertEquals(25, line.at(25)[0], 0.05);
    }

    @Test
    void passesThroughEveryPoint() {
        SplinePath curve = new SplinePath(List.of(p(0, 0, 0), p(10, 0, 5), p(20, 3, -5), p(30, 0, 0)));
        double[] mid = curve.atParam(1);
        assertEquals(10, mid[0], 1e-6);
        assertEquals(5, mid[2], 1e-6);
        double[] end = curve.at(curve.length());
        assertEquals(30, end[0], 1e-6);
    }

    @Test
    void extendsStraightBeyondTheEnds() {
        SplinePath line = new SplinePath(List.of(p(0, 0, 0), p(0, 0, 20)));
        double[] behind = line.at(-8);
        assertEquals(-8, behind[2], 0.05);
        assertEquals(0, behind[0], 0.05);
        double[] ahead = line.at(25);
        assertEquals(25, ahead[2], 0.05);
        assertEquals(1, line.tangent(10)[2], 1e-6);
    }

    @Test
    void sharpCornerDoesNotLoop() {
        // центростремительный сплайн не уходит далеко за пределы ломаной
        SplinePath corner = new SplinePath(List.of(p(0, 0, 0), p(20, 0, 0), p(20, 0, 1), p(0, 0, 1)));
        for (double d = 0; d <= corner.length(); d += 0.5) {
            double[] q = corner.at(d);
            assertTrue(q[0] < 23 && q[0] > -3, "x " + q[0]);
            assertTrue(q[2] < 4 && q[2] > -3, "z " + q[2]);
        }
    }

    @Test
    void singlePointStaysPut() {
        SplinePath one = new SplinePath(List.of(p(4, 5, 6)));
        assertEquals(0, one.length());
        assertEquals(5, one.at(100)[1]);
    }

    @Test
    void trapezoidProfileCoversTheWholeLengthSmoothly() {
        MotionProfile m = new MotionProfile(100, 10, 2);
        assertEquals(12, m.duration(), 1e-9);
        assertEquals(0, m.distanceAt(0), 1e-9);
        assertEquals(10, m.distanceAt(2), 1e-9); // разгон: половина скорости × время
        assertEquals(50, m.distanceAt(6), 1e-9); // середина
        assertEquals(100, m.distanceAt(12), 1e-9);
        assertEquals(100, m.distanceAt(99), 1e-9);
        double prev = 0;
        for (double t = 0; t <= 12; t += 0.05) {
            double d = m.distanceAt(t);
            assertTrue(d + 1e-9 >= prev);
            assertTrue(d - prev <= 10 * 0.05 + 1e-6, "не быстрее заданной скорости");
            prev = d;
        }
    }

    @Test
    void shortPathShrinksTheRamp() {
        MotionProfile m = new MotionProfile(4, 10, 3);
        assertEquals(0.4, m.ramp(), 1e-9);
        assertEquals(0.8, m.duration(), 1e-9);
        assertEquals(2, m.distanceAt(0.4), 1e-9);
    }

    @Test
    void cameraTurnsTheShortWayAcrossTheSeam() {
        CameraPath path = new CameraPath(
                List.of(new CameraPath.Key(0, 70, 0, 170, 0), new CameraPath.Key(20, 70, 0, -170, 10)), 5, 0);
        assertEquals(4, path.duration(), 1e-6);
        CameraPath.Pose mid = path.at(2);
        float yaw = (mid.yaw() % 360 + 360) % 360;
        assertEquals(180, yaw, 1.5);
        assertEquals(5, mid.pitch(), 1.5);
        assertEquals(10, mid.x(), 0.1);
        CameraPath.Pose end = path.at(10);
        assertEquals(20, end.x(), 1e-6);
    }

    @Test
    void orbitLooksAtTheCentre() {
        CameraPath.Pose a = CameraPath.orbit(0, 64, 0, 10, 5, 90, 0, 0);
        // старт 0°: камера на +Z от цели и смотрит назад, на −Z
        assertEquals(0, a.x(), 1e-6);
        assertEquals(10, a.z(), 1e-6);
        assertEquals(69, a.y(), 1e-6);
        assertEquals(180, Math.abs(a.yaw()), 1e-3);
        assertTrue(a.pitch() > 0, "смотрит вниз на цель");
        CameraPath.Pose b = CameraPath.orbit(0, 64, 0, 10, 0, 90, 0, 1);
        assertEquals(10, Math.hypot(b.x(), b.z()), 1e-6);
    }
}
