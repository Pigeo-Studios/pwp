package ru.lavafrai.uncomplicatedfpv.entity.relay;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class RelayRulesTest {
    @Test
    void rangeIsFractionOfDroneRange() {
        assertEquals(360.0, RelayRules.linkRange(600.0, 0.6), 1e-9);
        assertEquals(0.0, RelayRules.linkRange(600.0, -1.0), 1e-9);
        assertTrue(RelayRules.inRange(359.0, 360.0));
        assertFalse(RelayRules.inRange(361.0, 360.0));
        assertFalse(RelayRules.inRange(0.0, 0.0));
    }

    @Test
    void onlyOperatorAtTheMastIsConnected() {
        assertTrue(RelayRules.operatorConnected(3.0, 15.0));
        assertTrue(RelayRules.operatorConnected(15.0, 15.0));
        assertFalse(RelayRules.operatorConnected(15.5, 15.0));
        assertFalse(RelayRules.operatorConnected(0.0, 0.0));
    }

    @Test
    void shieldIsFullNearMastAndFadesToRangeEdge() {
        assertEquals(1.0, RelayRules.shield(0.0, 80.0, 360.0), 1e-9);
        assertEquals(1.0, RelayRules.shield(80.0, 80.0, 360.0), 1e-9);
        assertEquals(0.5, RelayRules.shield(220.0, 80.0, 360.0), 1e-9);
        assertEquals(0.0, RelayRules.shield(360.0, 80.0, 360.0), 1e-9);
        assertEquals(0.0, RelayRules.shield(500.0, 80.0, 360.0), 1e-9);
        double prev = 1.0;
        for (int d = 80; d <= 360; d += 10) {
            double s = RelayRules.shield(d, 80.0, 360.0);
            assertTrue(s <= prev + 1e-12, "защита не растёт с расстоянием: " + d);
            prev = s;
        }
    }

    @Test
    void shieldOffWhenRadiusZero() {
        assertEquals(0.0, RelayRules.shield(0.0, 0.0, 360.0), 1e-9);
    }

    @Test
    void rebLossSuppressedByShield() {
        assertEquals(0.0, RelayRules.rebLossDb(25.0, 1.0, 1.0), 1e-9);
        assertEquals(25.0, RelayRules.rebLossDb(25.0, 0.0, 1.0), 1e-9);
        assertEquals(12.5, RelayRules.rebLossDb(25.0, 1.0, 0.5), 1e-9);
        assertEquals(0.0, RelayRules.rebLossDb(-3.0, 0.0, 0.0), 1e-9);
    }

    @Test
    void relayWinsOnlyWhenClearlyBetter() {
        assertTrue(RelayRules.relayWins(0.2, 0.8));
        assertFalse(RelayRules.relayWins(0.8, 0.8));
        assertFalse(RelayRules.relayWins(0.9, 0.3));
    }
}
