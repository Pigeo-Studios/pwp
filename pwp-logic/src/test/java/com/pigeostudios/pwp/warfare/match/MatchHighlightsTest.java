package com.pigeostudios.pwp.warfare.match;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pigeostudios.pwp.warfare.match.MatchHighlights.Award;
import com.pigeostudios.pwp.warfare.match.MatchHighlights.Line;
import com.pigeostudios.pwp.warfare.match.MatchHighlights.Pick;
import java.util.List;
import org.junit.jupiter.api.Test;

/** «Лучшие по ролям» на экране итогов. */
class MatchHighlightsTest {
    private static Pick find(List<Pick> p, Award a) {
        return p.stream().filter(x -> x.award() == a).findFirst().orElse(null);
    }

    @Test
    void bestPerRole() {
        List<Line> lines = List.of(
                new Line("1", "Rifle", "BLUE", 9, 0, 0, 120, 1, 0),
                new Line("2", "Medic", "BLUE", 2, 6, 0, 130, 1, 0),
                new Line("3", "Truck", "RED", 1, 0, 40, 80, 2, 2),
                new Line("4", "Lead", "BLUE", 3, 1, 4, 70, 1, 1));
        List<Pick> p = MatchHighlights.pick(lines, "BLUE");
        assertEquals("Rifle", find(p, Award.SHOOTER).name());
        assertEquals(9, find(p, Award.SHOOTER).value());
        assertEquals("Medic", find(p, Award.MEDIC).name());
        assertEquals("Truck", find(p, Award.LOGISTICS).name());
        // лидер победившей команды впереди, хотя у красного отряд из одного
        assertEquals("Lead", find(p, Award.LEADER).name());
        assertEquals(120 + 130 + 70, find(p, Award.LEADER).value(), "очки всего отряда");
    }

    @Test
    void zeroContributionGivesNoAward() {
        List<Pick> p = MatchHighlights.pick(List.of(new Line("1", "A", "BLUE", 0, 0, 0, 0, 0, 0)), "BLUE");
        assertTrue(p.isEmpty());
    }

    @Test
    void tieBrokenByScoreThenName() {
        List<Pick> p = MatchHighlights.pick(
                List.of(new Line("1", "b", "RED", 5, 0, 0, 50, 0, 0), new Line("2", "a", "RED", 5, 0, 0, 60, 0, 0)),
                "BLUE");
        assertEquals("a", find(p, Award.SHOOTER).name(), "больше очков");
        p = MatchHighlights.pick(
                List.of(new Line("1", "b", "RED", 5, 0, 0, 50, 0, 0), new Line("2", "a", "RED", 5, 0, 0, 50, 0, 0)),
                "BLUE");
        assertEquals("a", find(p, Award.SHOOTER).name(), "по имени");
    }

    @Test
    void leaderBySquadScoreWithinWinner() {
        List<Line> lines = List.of(
                new Line("1", "L1", "BLUE", 0, 0, 0, 10, 1, 1),
                new Line("2", "M1", "BLUE", 0, 0, 0, 10, 1, 0),
                new Line("3", "L2", "BLUE", 0, 0, 0, 50, 2, 2),
                new Line("4", "LR", "RED", 0, 0, 0, 500, 3, 3));
        Pick lead = find(MatchHighlights.pick(lines, "BLUE"), Award.LEADER);
        assertEquals("L2", lead.name());
        assertEquals(50, lead.value());
        assertEquals(
                "LR", find(MatchHighlights.pick(lines, "NONE"), Award.LEADER).name(), "ничья — по очкам");
    }

    @Test
    void logisticsPointsFromScoreRules() {
        assertEquals(20 + 2, MatchHighlights.logisticsPoints(1000, 200));
        assertEquals(0, MatchHighlights.logisticsPoints(99, 99));
    }
}
