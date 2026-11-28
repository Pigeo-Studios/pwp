package com.pigeostudios.pwp.warfare.hud;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
}
