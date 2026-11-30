package com.pigeostudios.pwp.warfare.vehicles;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class DroneViewChunksTest {

    private static final int VIEW = 10;

    @Test
    void droneNearbyKeepsWholeOperatorView() {
        DroneViewChunks view = new DroneViewChunks();
        view.center(0, 0);
        view.center(2, -2);
        int radius = DroneViewChunks.operatorRadius(VIEW);
        for (int x = -radius; x <= radius; x++) {
            for (int z = -radius; z <= radius; z++) {
                assertTrue(view.kept(x, z, VIEW), x + " " + z);
            }
        }
    }

    @Test
    void farFlightLosesOnlyTheSideAwayFromDrone() {
        DroneViewChunks view = new DroneViewChunks();
        view.center(0, 0);
        view.center(8, 0);
        // буфер клиента: 13 чанков от центра; от x=8 дальний край — x=-5
        assertTrue(view.kept(-5, 0, VIEW));
        assertFalse(view.kept(-6, 0, VIEW));
        assertTrue(view.kept(11, 0, VIEW));
    }

    @Test
    void returningDroneDoesNotRestoreLostChunks() {
        DroneViewChunks view = new DroneViewChunks();
        view.center(100, 100);
        view.center(0, 0);
        assertFalse(view.kept(0, 0, VIEW));
    }

    @Test
    void nothingKnownMeansResend() {
        assertFalse(new DroneViewChunks().kept(0, 0, VIEW));
    }

    @Test
    void operatorAreaIncludesVanillaOuterRing() {
        assertTrue(DroneViewChunks.isOperatorChunk(11, -11, 0, 0, VIEW));
        assertFalse(DroneViewChunks.isOperatorChunk(12, 0, 0, 0, VIEW));
        assertTrue(DroneViewChunks.isOperatorChunk(105, 195, 100, 200, VIEW));
    }
}
