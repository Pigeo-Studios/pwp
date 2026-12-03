package com.pigeostudios.pwp.warfare.match;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class CaptureRulesTest {

    @Test
    void majorityMovesPointTieStalls() {
        assertEquals(new CaptureRules.Presence("BLUE", 1, false), CaptureRules.presence(5, 4));
        assertEquals(new CaptureRules.Presence("RED", 3, false), CaptureRules.presence(0, 3));
        assertEquals(new CaptureRules.Presence("NONE", 0, true), CaptureRules.presence(2, 2));
        assertEquals(new CaptureRules.Presence("NONE", 0, false), CaptureRules.presence(0, 0));
    }

    @Test
    void speedFollowsSquadCurveByAdvantage() {
        assertEquals(0F, CaptureRules.speedFactor(0), 1e-6);
        assertEquals(1F, CaptureRules.speedFactor(1), 1e-6);
        assertEquals(220F / 180F, CaptureRules.speedFactor(3), 1e-6);
        assertEquals(2.2F, CaptureRules.speedFactor(8), 1e-6);
        assertEquals(2.2F, CaptureRules.speedFactor(20), 1e-6);
        // 8 против 4 — медленнее, чем 8 против 0
        assertTrue(CaptureRules.speedFactor(4) < CaptureRules.speedFactor(8));
    }

    @Test
    void enemyPointNeedsThree() {
        assertFalse(CaptureRules.enoughPlayers("RED", "BLUE", 2, 3));
        assertTrue(CaptureRules.enoughPlayers("RED", "BLUE", 3, 3));
        assertTrue(CaptureRules.enoughPlayers("NEUTRAL", "BLUE", 1, 3));
        assertTrue(CaptureRules.enoughPlayers("BLUE", "BLUE", 1, 3));
        assertFalse(CaptureRules.enoughPlayers("NEUTRAL", "BLUE", 0, 3));
    }
}
