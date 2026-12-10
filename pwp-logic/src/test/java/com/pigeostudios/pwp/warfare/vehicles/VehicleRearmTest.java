package com.pigeostudios.pwp.warfare.vehicles;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class VehicleRearmTest {
    @Test
    void stepIsOnePercentAtLeastOne() {
        assertEquals(1, VehicleRearm.step(20));
        assertEquals(1, VehicleRearm.step(64));
        assertEquals(20, VehicleRearm.step(2000));
        assertEquals(1, VehicleRearm.step(1));
    }

    @Test
    void nextFillsUpToTargetOnly() {
        assertEquals(20, VehicleRearm.next(2000, 0));
        assertEquals(2000, VehicleRearm.next(2000, 1990));
        assertEquals(2000, VehicleRearm.next(2000, 2000));
        // лишнее не отнимаем
        assertEquals(2500, VehicleRearm.next(2000, 2500));
        assertEquals(0, VehicleRearm.next(0, 0));
    }

    @Test
    void emptyBoxRefillsInHundredSteps() {
        int cur = 0;
        int steps = 0;
        while (cur < 3000) {
            cur = VehicleRearm.next(3000, cur);
            steps++;
        }
        assertEquals(100, steps);
    }

    @Test
    void ammoKeysMatchSbwTypes() {
        assertTrue(VehicleRearm.AMMO_KEYS.contains("HeavyAmmo"));
        assertTrue(VehicleRearm.AMMO_KEYS.contains("RifleAmmo"));
        assertEquals(5, VehicleRearm.AMMO_KEYS.size());
    }
}
