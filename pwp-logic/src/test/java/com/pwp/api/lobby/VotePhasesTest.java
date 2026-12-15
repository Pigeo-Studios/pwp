package com.pwp.api.lobby;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class VotePhasesTest {
    @Test
    void quickStartDurations() {
        assertEquals(60, VotePhases.MAP_SECONDS);
        assertEquals(30, VotePhases.MODE_SECONDS);
        assertEquals(30, VotePhases.FACTION_SECONDS);
    }

    @Test
    void accelerateAtNinetyPercent() {
        assertTrue(VotePhases.accelerate(9, 10, 40));
        assertFalse(VotePhases.accelerate(8, 10, 40));
        assertFalse(VotePhases.accelerate(9, 10, VotePhases.ACCELERATED_SECONDS), "уже мало осталось");
        assertFalse(VotePhases.accelerate(0, 0, 60));
    }
}
