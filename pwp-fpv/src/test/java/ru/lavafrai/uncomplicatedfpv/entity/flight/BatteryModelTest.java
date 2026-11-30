package ru.lavafrai.uncomplicatedfpv.entity.flight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class BatteryModelTest {

    @Test
    void fullBatteryAtRestIsFourSFull() {
        assertEquals(16.8, BatteryModel.volts(1.0, 0.0), 1e-9);
    }

    @Test
    void voltageFallsWithCharge() {
        double prev = Double.MAX_VALUE;
        for (int i = 10; i >= 0; i--) {
            double v = BatteryModel.volts(i / 10.0, 0.0);
            assertTrue(v <= prev + 1e-9, "напряжение не растёт при разряде: " + i);
            prev = v;
        }
        assertTrue(BatteryModel.volts(0.0, 0.0) < 13.5);
    }

    @Test
    void throttleSagsVoltage() {
        assertTrue(BatteryModel.volts(0.5, 1.0) < BatteryModel.volts(0.5, 0.0));
    }

    @Test
    void currentGrowsWithThrottle() {
        assertTrue(BatteryModel.amps(0.2, 0.0) > BatteryModel.amps(0.02, 0.0));
        assertEquals(3.0, BatteryModel.amps(0.0, 0.0), 1e-9);
    }

    @Test
    void ampHoursPerTick() {
        // 36 А в течение часа (72000 тиков) = 36 А·ч
        assertEquals(36.0, BatteryModel.ampHoursPerTick(36.0) * 72000, 1e-9);
    }
}
