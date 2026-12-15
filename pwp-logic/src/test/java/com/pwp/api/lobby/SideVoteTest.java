package com.pwp.api.lobby;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;

class SideVoteTest {
    private static final List<String> SIX = List.of("ua", "us", "nato", "ru", "ins", "pmc");

    @Test
    void sixFactionsGiveThreePerColumn() {
        SideVote.Columns c = SideVote.columns(SIX);
        assertEquals(List.of("ua", "us", "nato"), c.team1());
        assertEquals(List.of("ru", "ins", "pmc"), c.team2());
        assertTrue(c.needsVote());
        assertTrue(c.valid("us", "pmc"));
        assertFalse(c.valid("ru", "ua"), "фракция чужой колонки — не голос");
    }

    @Test
    void moreThanSixStillThreePerColumn() {
        SideVote.Columns c = SideVote.columns(List.of("a", "b", "c", "d", "e", "f", "g", "h"));
        assertEquals(3, c.team1().size());
        assertEquals(3, c.team2().size());
    }

    @Test
    void fewerThanSixSplitInHalves() {
        // раньше при < 6 вариантов голоса молча отбрасывались
        SideVote.Columns four = SideVote.columns(List.of("a", "b", "c", "d"));
        assertEquals(List.of("a", "b"), four.team1());
        assertEquals(List.of("c", "d"), four.team2());
        SideVote.Columns five = SideVote.columns(List.of("a", "b", "c", "d", "e"));
        assertEquals(2, five.team1().size());
        assertEquals(3, five.team2().size());
        SideVote.Columns two = SideVote.columns(List.of("a", "b"));
        assertEquals(List.of("a"), two.team1());
        assertEquals(List.of("b"), two.team2());
        assertFalse(two.needsVote(), "по одному варианту — фаза пропускается");
        SideVote.Columns one = SideVote.columns(List.of("a"));
        assertTrue(one.team1().isEmpty() && one.team2().isEmpty());
    }

    @Test
    void columnsAreCountedSeparatelyNotAsPairs() {
        SideVote.Columns c = SideVote.columns(SIX);
        // пары все разные, но по колонкам: ua 2, ru 2
        List<String[]> votes =
                List.of(new String[] {"ua", "ru"}, new String[] {"ua", "ins"}, new String[] {"us", "ru"});
        for (int seed = 0; seed < 50; seed++) {
            assertArrayEquals(new String[] {"ua", "ru"}, c.result(votes, new Random(seed)));
        }
    }

    @Test
    void tieInColumnIsRandomAmongLeaders() {
        SideVote.Columns c = SideVote.columns(SIX);
        List<String[]> votes = List.of(new String[] {"ua", "ru"}, new String[] {"us", "ru"});
        Set<String> blue = new HashSet<>();
        Random rnd = new Random(42);
        for (int i = 0; i < 200; i++) {
            String[] r = c.result(votes, rnd);
            assertEquals("ru", r[1]);
            blue.add(r[0]);
        }
        assertEquals(Set.of("ua", "us"), blue);
    }

    @Test
    void noVotesPicksFromEachColumn() {
        SideVote.Columns c = SideVote.columns(SIX);
        for (int seed = 0; seed < 50; seed++) {
            String[] r = c.result(List.of(), new Random(seed));
            assertTrue(c.team1().contains(r[0]));
            assertTrue(c.team2().contains(r[1]));
        }
        assertNull(SideVote.columns(List.of()).result(List.of(), new Random(1))[0]);
    }
}
