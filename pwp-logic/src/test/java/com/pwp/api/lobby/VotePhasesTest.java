package com.pwp.api.lobby;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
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

    @Test
    void modeWinnerWithoutVotesIsFirstOffered() {
        // сидинг предложил только «Плацдарм», никто не голосовал — раньше выходил AAS
        assertEquals("micro", VotePhases.modeWinner(Map.of(), List.of("micro")));
        assertEquals("raas", VotePhases.modeWinner(Map.of("aas", 1, "raas", 3), List.of("aas", "invasion", "raas")));
        // ничья — раньше в списке
        assertEquals("aas", VotePhases.modeWinner(Map.of("aas", 2, "raas", 2), List.of("aas", "raas")));
        // голос за режим вне списка не считается
        assertEquals("micro", VotePhases.modeWinner(Map.of("aas", 5), List.of("micro")));
        assertEquals("aas", VotePhases.modeWinner(Map.of(), List.of()));
    }

    @Test
    void chatAnnouncesOnlySixtyAndThirty() {
        org.junit.jupiter.api.Assertions.assertTrue(VotePhases.announceRemaining(60));
        org.junit.jupiter.api.Assertions.assertTrue(VotePhases.announceRemaining(30));
        for (int s : new int[] {120, 15, 10, 5, 4, 3, 2, 1, 0}) {
            org.junit.jupiter.api.Assertions.assertFalse(VotePhases.announceRemaining(s));
        }
    }
}
