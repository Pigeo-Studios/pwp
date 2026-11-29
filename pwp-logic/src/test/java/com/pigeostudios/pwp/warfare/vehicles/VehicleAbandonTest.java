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

    @Test
    void warnsOnceAMinuteBeforeReturn() {
        long limit = 3600; // 180 с
        assertEquals(false, VehicleAbandon.shouldWarn(0, 20 * 100, limit, false), "до возврата 80 с — рано");
        assertEquals(true, VehicleAbandon.shouldWarn(0, 20 * 120, limit, false), "ровно минута — предупредить");
        assertEquals(false, VehicleAbandon.shouldWarn(0, 20 * 130, limit, true), "уже предупредили");
        assertEquals(false, VehicleAbandon.shouldWarn(-1, 20 * 130, limit, false), "не брошена");
        assertEquals(true, VehicleAbandon.shouldWarn(0, 0, 20 * 30, false), "срок короче минуты — сразу");
    }

    @org.junit.jupiter.api.Test
    void parkedAtPadIsNotAbandoned() {
        org.junit.jupiter.api.Assertions.assertTrue(VehicleAbandon.parkedAtPad(10 * 10));
        org.junit.jupiter.api.Assertions.assertFalse(VehicleAbandon.parkedAtPad(40 * 40));
    }

    @Test
    void anyPlayerNearbyKeepsVehicle() {
        // враг у машины (идёт бой) — тоже не брошена: подойти к ней может быть нельзя
        assertEquals(-1L, VehicleAbandon.since(50, 100, false, true, false));
        assertEquals(10, VehicleAbandon.DEFAULT_MINUTES);
    }
}
