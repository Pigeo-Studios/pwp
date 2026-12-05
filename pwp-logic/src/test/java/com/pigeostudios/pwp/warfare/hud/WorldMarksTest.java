package com.pigeostudios.pwp.warfare.hud;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class WorldMarksTest {

    @Test
    void visibleInRangeAndFadesAtEdge() {
        assertEquals(0F, WorldMarks.alpha(WorldMarks.Kind.ENEMY, 2, 1F));
        assertEquals(1F, WorldMarks.alpha(WorldMarks.Kind.ENEMY, 100, 1F));
        float edge = WorldMarks.alpha(WorldMarks.Kind.ENEMY, 380, 1F);
        assertTrue(edge > 0F && edge < 1F);
        assertEquals(0F, WorldMarks.alpha(WorldMarks.Kind.ENEMY, 401, 1F));
        assertEquals(1F, WorldMarks.alpha(WorldMarks.Kind.ORDER, 1500, 1F));
        assertEquals(0.5F, WorldMarks.alpha(WorldMarks.Kind.FRIENDLY, 100, 0.5F));
    }

    @Test
    void onlyOrdersAndPingsInWorld() {
        assertTrue(WorldMarks.inWorld(WorldMarks.Kind.ORDER));
        assertTrue(WorldMarks.inWorld(WorldMarks.Kind.PING));
        assertFalse(WorldMarks.inWorld(WorldMarks.Kind.FRIENDLY));
        assertFalse(WorldMarks.inWorld(WorldMarks.Kind.ENEMY));
        // ворота трассы «Стрельбища» — в мире и с дальномером
        assertTrue(WorldMarks.inWorld(WorldMarks.Kind.RANGE_GATE));
        assertTrue(WorldMarks.rangefinder(WorldMarks.Kind.RANGE_GATE));
    }

    @Test
    void rangefinderOnlyOnOrders() {
        assertTrue(WorldMarks.rangefinder(WorldMarks.Kind.ORDER));
        assertFalse(WorldMarks.rangefinder(WorldMarks.Kind.PING));
        assertFalse(WorldMarks.rangefinder(WorldMarks.Kind.FRIENDLY));
        assertFalse(WorldMarks.rangefinder(WorldMarks.Kind.ENEMY));
    }

    @Test
    void fireteamMarksSeenBySlAndThatFireteam() {
        assertTrue(WorldMarks.seesFireteamMark(true, false));
        assertTrue(WorldMarks.seesFireteamMark(false, true));
        assertFalse(WorldMarks.seesFireteamMark(false, false));
    }

    @Test
    void onlyLeadersPlace() {
        assertTrue(WorldMarks.canPlace(true, false));
        assertTrue(WorldMarks.canPlace(false, true));
        assertFalse(WorldMarks.canPlace(false, false));
    }
}
