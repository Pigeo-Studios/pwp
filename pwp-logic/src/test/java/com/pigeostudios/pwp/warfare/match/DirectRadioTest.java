package com.pigeostudios.pwp.warfare.match;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class DirectRadioTest {
    @Test
    void onlySquadLeaderToAnotherSquad() {
        assertTrue(DirectRadio.allowed(true, 3, 5));
        assertFalse(DirectRadio.allowed(false, 3, 5));
        assertFalse(DirectRadio.allowed(true, 3, 3));
        assertFalse(DirectRadio.allowed(true, 3, 0));
    }

    @Test
    void packetRange() {
        assertTrue(DirectRadio.validTarget(DirectRadio.OFF));
        assertTrue(DirectRadio.validTarget(DirectRadio.COMMANDER));
        assertTrue(DirectRadio.validTarget(12));
        assertFalse(DirectRadio.validTarget(-2));
        assertFalse(DirectRadio.validTarget(1_000_000));
    }
}
