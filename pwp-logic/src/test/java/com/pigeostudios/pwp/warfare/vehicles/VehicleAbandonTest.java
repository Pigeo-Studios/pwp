package com.pigeostudios.pwp.warfare.vehicles;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class VehicleAbandonTest {

    @Test
    void abandonedOnlyWithoutCrewFriendsAndOutsideMain() {
        assertEquals(100L, VehicleAbandon.since(-1, 100, false, false, false));
        assertEquals(-1L, VehicleAbandon.since(50, 100, true, false, false));
        assertEquals(-1L, VehicleAbandon.since(50, 100, false, true, false));
        assertEquals(-1L, VehicleAbandon.since(50, 100, false, false, true));
        assertEquals(50L, VehicleAbandon.since(50, 100, false, false, false));
    }

    @Test
    void returnsAfterLimit() {
        assertEquals(VehicleAbandon.Action.KEEP, VehicleAbandon.step(-1, 10_000, 3600));
        assertEquals(VehicleAbandon.Action.KEEP, VehicleAbandon.step(100, 3699, 3600));
        assertEquals(VehicleAbandon.Action.RETURN, VehicleAbandon.step(100, 3700, 3600));
        assertEquals(VehicleAbandon.Action.KEEP, VehicleAbandon.step(100, 99_999, 0));
        assertEquals(180, VehicleAbandon.secondsLeft(0, 0, 3600));
        assertEquals(0, VehicleAbandon.secondsLeft(-1, 0, 3600));
    }
}
