package com.pigeostudios.pwp.warfare.vehicles;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

class DivisionVoteTest {
    private static final List<String> IDS = List.of("armored", "light", "logistics");

    @Test
    void neededOnlyForAutoChoiceWithAlternatives() {
        assertTrue(DivisionVote.needed(true, 2));
        assertFalse(DivisionVote.needed(false, 5)); // выбрал админ или лобби
        assertFalse(DivisionVote.needed(true, 1));
    }

    @Test
    void majorityWins() {
        assertEquals("light", DivisionVote.winner(IDS, List.of("light", "light", "armored"), "armored", new Random(1)));
    }

    @Test
    void tieAndSilenceKeepTheRandomChoice() {
        assertEquals("logistics", DivisionVote.winner(IDS, List.of(), "logistics", new Random(1)));
        assertEquals("armored", DivisionVote.winner(IDS, List.of("light", "armored"), "armored", new Random(1)));
    }

    @Test
    void tieWithoutFallbackPicksOneOfLeaders() {
        String w = DivisionVote.winner(IDS, List.of("light", "armored"), "logistics", new Random(7));
        assertTrue(w.equals("light") || w.equals("armored"), w);
    }

    @Test
    void foreignVotesAreIgnored() {
        assertEquals("light", DivisionVote.winner(IDS, List.of("hack", "hack", "light"), "armored", new Random(1)));
        assertEquals(0, DivisionVote.count(IDS, List.of("hack")).get("armored"));
    }
}
