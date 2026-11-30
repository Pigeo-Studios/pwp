package com.pigeostudios.pwp.warfare.bots;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

class BotAimTest {
    @Test
    void turnsTheShortWayRound() {
        assertEquals(20F, BotAim.delta(170, -170), 0.01F);
        assertEquals(-20F, BotAim.delta(-170, 170), 0.01F);
        assertEquals(175F, BotAim.turn(170, -170, 5), 0.01F);
        assertEquals(10F, BotAim.turn(0, 10, 30), 0.01F);
        assertEquals(-4F, BotAim.turn(0, -90, 4), 0.01F);
    }

    @Test
    void pitchIsNegativeUpwards() {
        assertEquals(-45F, BotAim.pitchTo(10, 10, 0), 0.01F);
        assertEquals(45F, BotAim.pitchTo(0, -10, 10), 0.01F);
        assertEquals(0F, BotAim.pitchTo(3, 0, 4), 0.01F);
    }

    @Test
    void fireIds() {
        assertEquals(BotFire.ENEMY, BotFire.byId("enemy"));
        assertNull(BotFire.byId("all"));
    }
}
