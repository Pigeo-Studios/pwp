package ru.lavafrai.uncomplicatedfpv.entity.flight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class VerticalFlightTest {
    private static final double FAR = Double.POSITIVE_INFINITY;
    private static final VerticalFlight.Tuning FPV = VerticalFlight.Tuning.FPV;

    /** SBW держит кнопку «вверх» N тиков: желаемая скорость растёт без предела. */
    private static double sbwClimb(int holdTicks) {
        return 0.05 * holdTicks;
    }

    @Test
    void climbIsCappedAtMaxClimb() {
        double vy = 0.0;
        for (int tick = 1; tick <= 200; tick++) vy = VerticalFlight.next(vy, sbwClimb(tick), FAR, FPV);
        assertEquals(FPV.maxClimb(), vy, 1e-9);
    }

    @Test
    void climbAcceleratesGradually() {
        double vy = VerticalFlight.next(0.0, sbwClimb(1), FAR, FPV);
        assertTrue(vy <= FPV.accel() + 1e-9, "первый тик не быстрее разгона: " + vy);
        int ticks = 0;
        vy = 0.0;
        while (vy < FPV.maxClimb() - 1e-9 && ticks < 100) vy = VerticalFlight.next(vy, sbwClimb(++ticks), FAR, FPV);
        assertTrue(ticks >= 8, "до полного подъёма не мгновенно: " + ticks + " тиков");
    }

    @Test
    void releasingStopsWithInertiaNotInstantly() {
        double vy = FPV.maxClimb();
        vy = VerticalFlight.next(vy, 0.0, FAR, FPV);
        assertTrue(vy > 0.0, "после отпускания дрон ещё идёт вверх");
        int ticks = 1;
        while (vy > 1e-9 && ticks < 100) {
            vy = VerticalFlight.next(vy, 0.0, FAR, FPV);
            ticks++;
        }
        assertEquals(0.0, vy, 1e-9);
        assertTrue(ticks <= 10, "но останавливается быстро: " + ticks);
    }

    @Test
    void descentIsCappedAndSoftensNearGround() {
        double vy = 0.0;
        for (int tick = 1; tick <= 100; tick++) vy = VerticalFlight.next(vy, -sbwClimb(tick), FAR, FPV);
        assertEquals(-FPV.maxDescent(), vy, 1e-9);
        // Над самой землёй спуск не быстрее скорости касания
        for (int i = 0; i < 20; i++) vy = VerticalFlight.next(vy, -5.0, 0.0, FPV);
        assertEquals(-FPV.touchdownSpeed(), vy, 1e-9);
    }

    @Test
    void groundEffectIsSmoothWithHeight() {
        double high = settle(-5.0, FPV.groundEffectHeight());
        double mid = settle(-5.0, FPV.groundEffectHeight() / 2);
        double low = settle(-5.0, 0.0);
        assertTrue(high < mid && mid < low, high + " < " + mid + " < " + low);
    }

    @Test
    void mavicIsSlowerThanFpv() {
        double fpv = 0.0;
        double mavic = 0.0;
        for (int tick = 1; tick <= 200; tick++) {
            fpv = VerticalFlight.next(fpv, sbwClimb(tick), FAR, FPV);
            mavic = VerticalFlight.next(mavic, sbwClimb(tick), FAR, VerticalFlight.Tuning.MAVIC);
        }
        assertTrue(mavic < fpv);
    }

    private static double settle(double desired, double height) {
        double vy = 0.0;
        for (int i = 0; i < 100; i++) vy = VerticalFlight.next(vy, desired, height, FPV);
        return vy;
    }
}
