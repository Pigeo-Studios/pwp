package com.pigeostudios.pwp.warfare.vehicles;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pigeostudios.pwp.warfare.vehicles.PadTimer.Action;
import com.pigeostudios.pwp.warfare.vehicles.VehicleCategory.PadSize;
import org.junit.jupiter.api.Test;

class PadTimerTest {
    @Test
    void firstSpawnAfterInitialThenRespawnAfterLoss() {
        PadTimer t = new PadTimer();
        assertEquals(Action.NONE, t.step(100, true, false, false, 5, 60));
        assertEquals(200, t.targetTick());
        assertEquals(Action.NONE, t.step(199, true, false, false, 5, 60));
        assertEquals(Action.SPAWN, t.step(200, true, false, false, 5, 60));
        t.spawned();
        assertTrue(t.hasSpawnedOnce());
        assertEquals(Action.NONE, t.step(300, true, true, false, 5, 60));
        assertEquals(0, t.targetTick());
        // машину потеряли — 60 с
        assertEquals(Action.NONE, t.step(400, true, false, false, 5, 60));
        assertEquals(400 + 60 * 20, t.targetTick());
        assertEquals(Action.SPAWN, t.step(400 + 1200, true, false, false, 5, 60));
    }

    @Test
    void occupiedPadWaitsAndKeepsTimer() {
        PadTimer t = new PadTimer();
        t.step(0, true, false, false, 0, 60);
        assertEquals(Action.BLOCKED, t.step(1, true, false, true, 0, 60));
        assertTrue(t.blocked());
        assertEquals(Action.BLOCKED, t.step(50, true, false, true, 0, 60));
        assertEquals(Action.SPAWN, t.step(51, true, false, false, 0, 60));
        assertFalse(t.blocked());
    }

    @Test
    void inactivePhaseResets() {
        PadTimer t = new PadTimer();
        t.step(0, true, false, false, 10, 60);
        t.spawned();
        t.step(10, false, false, false, 10, 60);
        assertFalse(t.hasSpawnedOnce());
        assertEquals(0, t.targetTick());
    }

    @Test
    void spawnFailureRetriesByRespawn() {
        // выставить не вышло (машина так и не появилась): следующий шаг ставит таймер респавна, а не зависает
        PadTimer t = new PadTimer();
        t.step(0, true, false, false, 0, 30);
        t.spawned();
        t.step(5, true, false, false, 0, 30);
        assertEquals(5 + 30 * 20, t.targetTick());
    }

    @Test
    void secondsAndFormat() {
        assertEquals(0, PadTimer.secondsLeft(0, 100));
        assertEquals(1, PadTimer.secondsLeft(101, 100));
        assertEquals(3, PadTimer.secondsLeft(160, 100));
        assertEquals("45", PadTimer.format(45));
        assertEquals("1:05", PadTimer.format(65));
    }

    @Test
    void categories() {
        assertEquals(PadSize.L, VehicleCategory.padSize("tank", null));
        assertEquals(PadSize.HELI, VehicleCategory.padSize("HELI_ATTACK", ""));
        assertEquals(PadSize.M, VehicleCategory.padSize("TRANSPORT", null));
        assertEquals(PadSize.M, VehicleCategory.padSize(null, null));
        assertEquals(PadSize.S, VehicleCategory.padSize("TANK", "s"));
        assertEquals(PadSize.L, VehicleCategory.padSize("TANK", "huge"));
        assertEquals("ifv_g", VehicleCategory.icon("IFV", true));
        assertEquals("aaa_r", VehicleCategory.icon("aa", false));
        assertNull(VehicleCategory.icon("CAS_FIGHTER", true));
        assertNull(VehicleCategory.icon("", true));
        assertEquals("pwpwarfare.vehicle.category.heli_attack", VehicleCategory.langKey("HELI_ATTACK"));
    }

    @Test
    void adminRespawnSpawnsAtOnce() {
        PadTimer t = new PadTimer();
        t.step(0, true, false, false, 0, 600);
        t.spawned();
        t.forceNow(1000); // админ убрал машину — новая сразу, а не через 600 с
        assertEquals(Action.SPAWN, t.step(1000, true, false, false, 0, 600));
        t.forceNow(2000);
        assertEquals(Action.BLOCKED, t.step(2000, true, false, true, 0, 600), "занято — ждём, как обычно");
    }
}
