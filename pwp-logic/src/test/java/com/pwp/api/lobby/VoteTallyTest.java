package com.pwp.api.lobby;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;

class VoteTallyTest {
    private static final List<String> OFFERED = List.of("a", "b", "c");

    @Test
    void countIgnoresVotesOutsideOffered() {
        Map<String, Integer> c = VoteTally.count(List.of("a", "a", "b", "zzz"), OFFERED);
        assertEquals(2, c.get("a"));
        assertEquals(1, c.get("b"));
        assertFalse(c.containsKey("zzz"));
    }

    @Test
    void singleLeaderWins() {
        Map<String, Integer> c = VoteTally.count(List.of("b", "b", "c"), OFFERED);
        assertEquals("b", VoteTally.leader(c, OFFERED));
        assertFalse(VoteTally.tied(c, OFFERED));
        for (int seed = 0; seed < 20; seed++) assertEquals("b", VoteTally.winner(c, OFFERED, new Random(seed)));
    }

    @Test
    void noVotesFallsBackToFirstOffered() {
        assertEquals("a", VoteTally.winner(Map.of(), OFFERED, new Random(1)));
        assertNull(VoteTally.leader(Map.of(), OFFERED));
        assertNull(VoteTally.winner(Map.of(), List.of(), new Random(1)));
    }

    @Test
    void tieIsRandomAmongLeadersOnly() {
        // раньше ничья всегда отдавалась первому варианту списка
        Map<String, Integer> c = VoteTally.count(List.of("b", "c", "b", "c", "a"), OFFERED);
        assertTrue(VoteTally.tied(c, OFFERED));
        assertEquals(List.of("b", "c"), VoteTally.leaders(c, OFFERED));
        assertNull(VoteTally.leader(c, OFFERED), "при ничьей экран не называет лидера");
        Set<String> seen = new HashSet<>();
        Random rnd = new Random(42);
        for (int i = 0; i < 200; i++) seen.add(VoteTally.winner(c, OFFERED, rnd));
        assertEquals(Set.of("b", "c"), seen);
    }
}
