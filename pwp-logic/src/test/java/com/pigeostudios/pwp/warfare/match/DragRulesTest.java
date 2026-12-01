package com.pigeostudios.pwp.warfare.match;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class DragRulesTest {
    @Test
    void startConditions() {
        assertNull(DragRules.canStart(true, true, false, false, 2.0, false, false));
        assertEquals(DragRules.Deny.NOT_ALLY, DragRules.canStart(false, true, false, false, 1, false, false));
        assertEquals(DragRules.Deny.NOT_DOWNED, DragRules.canStart(true, false, false, false, 1, false, false));
        assertEquals(DragRules.Deny.SELF_DOWNED, DragRules.canStart(true, true, true, false, 1, false, false));
        assertEquals(DragRules.Deny.IN_VEHICLE, DragRules.canStart(true, true, false, true, 1, false, false));
        assertEquals(DragRules.Deny.TOO_FAR, DragRules.canStart(true, true, false, false, 3.5, false, false));
        assertEquals(DragRules.Deny.TAKEN, DragRules.canStart(true, true, false, false, 1, true, false));
        assertEquals(DragRules.Deny.PAUSED, DragRules.canStart(true, true, false, false, 1, false, true));
        assertEquals("pwpwarfare.drag.deny.too_far", DragRules.Deny.TOO_FAR.key());
    }

    @Test
    void stepReleasesOnTurnDistanceKeyState() {
        assertEquals(DragRules.Step.KEEP, DragRules.step(true, true, 0, 10, 0, 1.3));
        assertEquals(DragRules.Step.RELEASED, DragRules.step(true, false, 0, 0, 0, 1.3));
        assertEquals(DragRules.Step.TURNED, DragRules.step(true, true, 0, 19, 0, 1.3));
        assertEquals(DragRules.Step.TURNED, DragRules.step(true, true, 100, 115, 0, 1.3));
        assertEquals(DragRules.Step.TOO_FAR, DragRules.step(true, true, 0, 0, 0, 4.1));
        assertEquals(DragRules.Step.BROKEN, DragRules.step(false, true, 0, 0, 0, 1));
        // переход через 180/-180 — не разворот
        assertEquals(DragRules.Step.KEEP, DragRules.step(true, true, 179, -179, 175, 1));
    }

    @Test
    void holdPointInFrontOfDragger() {
        double[] south = DragRules.holdPoint(0, 0, 0F); // yaw 0 — смотрит на +Z
        assertEquals(0, south[0], 1e-9);
        assertEquals(DragRules.HOLD_DISTANCE, south[1], 1e-9);
        double[] west = DragRules.holdPoint(10, 10, 90F); // yaw 90 — на −X
        assertEquals(10 - DragRules.HOLD_DISTANCE, west[0], 1e-9);
        assertEquals(10, west[1], 1e-9);
    }

    @Test
    void clientFollowsServerCorrectsOnlyWhenFar() {
        // клиент раненого идёт к точке сам, шаг ограничен
        double[] near = DragRules.followStep(0, 0, 0.1, -0.2);
        assertEquals(0.1, near[0], 1e-9);
        assertEquals(-0.2, near[1], 1e-9);
        double[] far = DragRules.followStep(0, 0, 3, 4);
        assertEquals(DragRules.MAX_FOLLOW_STEP * 0.6, far[0], 1e-9);
        assertEquals(DragRules.MAX_FOLLOW_STEP * 0.8, far[1], 1e-9);
        // обычное отставание по пингу (полблока) сервер не трогает, отрыв — ставит телепортом
        assertFalse(DragRules.needsCorrection(0.4, 0, 0.3));
        assertFalse(DragRules.needsCorrection(1.9, 1.0, 0));
        assertTrue(DragRules.needsCorrection(1.5, 0, 1.5));
        assertTrue(DragRules.needsCorrection(0, 2.0, 0));
    }

    @Test
    void onlyBackward() {
        assertEquals(0F, DragRules.clampForward(1F));
        assertEquals(-1F, DragRules.clampForward(-1F));
        assertEquals(180F - 360F, DragRules.wrap(180F));
        assertEquals(-90F, DragRules.wrap(270F));
    }
}
