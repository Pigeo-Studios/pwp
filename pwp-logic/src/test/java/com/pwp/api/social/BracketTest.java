package com.pwp.api.social;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pwp.api.social.Bracket.Format;
import com.pwp.api.social.Bracket.Match;
import com.pwp.api.social.Bracket.Side;
import com.pwp.api.social.Bracket.Spec;
import com.pwp.api.social.Bracket.Status;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class BracketTest {
    private static List<Long> teams(int n) {
        List<Long> out = new ArrayList<>();
        for (long i = 1; i <= n; i++) out.add(i * 10);
        return out;
    }

    /** Доиграть сетку: в каждом готовом матче побеждает команда с меньшим id (сильнейший посев). */
    private static List<Match> playOut(List<Spec> specs, List<Long> seeds, Map<Integer, Long> results) {
        for (int guard = 0; guard < 200; guard++) {
            List<Match> r = Bracket.resolve(specs, seeds, results);
            boolean any = false;
            for (Match m : r) {
                if (m.playable()) {
                    results.put(m.spec().index(), Math.min(m.a(), m.b()));
                    any = true;
                }
            }
            if (!any) return r;
        }
        throw new AssertionError("сетка не доигрывается");
    }

    @Test
    void seedOrderSpreadsTopSeeds() {
        int[] o = Bracket.seedOrder(8);
        assertEquals(
                List.of(0, 7, 3, 4, 1, 6, 2, 5),
                java.util.Arrays.stream(o).boxed().toList());
    }

    @Test
    void singleElimWithByesTopSeedsSkipFirstRound() {
        List<Spec> specs = Bracket.build(Format.SINGLE, 5);
        assertEquals(7, specs.size()); // 8 мест: 4 + 2 + 1
        List<Match> r = Bracket.resolve(specs, teams(5), Map.of());
        // посевы 1–3 проходят без соперника, играют только 4 и 5
        int ready = 0, done = 0;
        for (Match m : r) {
            if (m.spec().round() != 1) continue;
            if (m.status() == Status.READY) ready++;
            if (m.status() == Status.DONE) done++;
        }
        assertEquals(1, ready);
        assertEquals(3, done);
        Match first = r.stream().filter(Match::playable).findFirst().orElseThrow();
        assertEquals(Set.of(40L, 50L), Set.of(first.a(), first.b()));
    }

    @Test
    void singleElimPlacesAndChampion() {
        List<Spec> specs = Bracket.build(Format.SINGLE, 4);
        List<Match> r = playOut(specs, teams(4), new HashMap<>());
        assertEquals(10L, Bracket.champion(r));
        Map<Long, Integer> places = Bracket.places(r);
        assertEquals(1, places.get(10L));
        assertEquals(2, places.get(20L));
        assertEquals(3, places.get(30L));
        assertEquals(3, places.get(40L));
    }

    @Test
    void wrongWinnerIgnored() {
        List<Spec> specs = Bracket.build(Format.SINGLE, 2);
        List<Match> r = Bracket.resolve(specs, teams(2), Map.of(0, 999L));
        assertEquals(Status.READY, r.get(0).status());
        assertNull(Bracket.champion(r));
    }

    @Test
    void doubleElimEveryTeamLosesTwiceExceptChampion() {
        for (int n = 3; n <= 16; n++) {
            List<Spec> specs = Bracket.build(Format.DOUBLE, n);
            assertEquals(Side.F, specs.get(specs.size() - 1).side());
            Map<Integer, Long> results = new HashMap<>();
            List<Match> r = playOut(specs, teams(n), results);
            Long champ = Bracket.champion(r);
            assertEquals(10L, champ, "n=" + n);
            Map<Long, Integer> losses = new HashMap<>();
            for (Match m : r) if (m.real()) losses.merge(m.loser(), 1, Integer::sum);
            for (long t : teams(n)) {
                int l = losses.getOrDefault(t, 0);
                if (t == champ) assertEquals(0, l, "чемпион без поражений, n=" + n);
                else if (t == 20L) assertTrue(l >= 1, "финалист проиграл, n=" + n);
                else assertEquals(2, l, "до двух поражений: команда " + t + ", n=" + n);
            }
            Map<Long, Integer> places = Bracket.places(r);
            assertEquals(1, places.get(10L));
            assertEquals(2, places.get(20L));
            if (n >= 3) assertEquals(3, places.get(30L), "n=" + n);
        }
    }

    @Test
    void allMatchesHaveDistinctTeams() {
        List<Spec> specs = Bracket.build(Format.DOUBLE, 8);
        List<Match> r = playOut(specs, teams(8), new HashMap<>());
        Set<Long> seen = new HashSet<>();
        for (Match m : r) {
            if (!m.real()) continue;
            assertTrue(!m.a().equals(m.b()));
            seen.add(m.a());
            seen.add(m.b());
        }
        assertEquals(8, seen.size());
    }

    @Test
    void tooFewTeams() {
        assertEquals(0, Bracket.build(Format.SINGLE, 1).size());
        // двойное на двоих — одиночное: один матч
        assertEquals(1, Bracket.build(Format.DOUBLE, 2).size());
    }
}
