package com.pigeostudios.pwp.warfare.stats;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pigeostudios.pwp.warfare.stats.ContributionReel.Card;
import com.pigeostudios.pwp.warfare.stats.ContributionReel.Item;
import com.pigeostudios.pwp.warfare.stats.ContributionReel.Plan;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class ContributionReelTest {
    private static List<Item> sample() {
        return List.of(
                new Item("kill", 6, 60),
                new Item("assist", 4, 20),
                new Item("revive", 2, 30),
                new Item("capture", 2, 50),
                new Item("build", 500, 5),
                new Item("teamkill", 1, -20),
                new Item("heal", 0, 0));
    }

    @Test
    void fromWeakestToStrongest() {
        List<Item> o = ContributionReel.order(sample());
        assertEquals(6, o.size(), "нулевая категория не показывается");
        assertEquals("teamkill", o.get(0).id(), "минус — первым");
        assertEquals("kill", o.get(o.size() - 1).id(), "главная — последней");
        for (int i = 1; i < o.size(); i++)
            assertTrue(o.get(i - 1).points() <= o.get(i).points());
    }

    @Test
    void keepsHeaviestWhenTooMany() {
        List<Item> many = new ArrayList<>();
        for (int i = 0; i < 12; i++) many.add(new Item("c" + i, 1, i + 1));
        List<Item> o = ContributionReel.order(many);
        assertEquals(ContributionReel.MAX_CARDS, o.size());
        assertEquals(5, o.get(0).points(), "отброшены самые слабые");
        assertEquals(12, o.get(o.size() - 1).points());
    }

    @Test
    void rhythmAcceleratesThenPausesBeforeTop() {
        Plan p = ContributionReel.plan(sample(), 215);
        List<Card> c = p.cards();
        assertTrue(c.get(c.size() - 1).top());
        long g1 = c.get(1).startMs() - c.get(0).startMs();
        long g2 = c.get(2).startMs() - c.get(1).startMs();
        assertTrue(g2 < g1, "ритм ускоряется");
        long beforeTop = c.get(c.size() - 1).startMs() - c.get(c.size() - 2).startMs();
        long prev = c.get(c.size() - 2).startMs() - c.get(c.size() - 3).startMs();
        assertTrue(beforeTop > prev, "пауза перед главной");
        assertTrue(c.get(0).pitch() < c.get(c.size() - 2).pitch(), "тон растёт");
    }

    @Test
    void phasesFollowEachOther() {
        Plan p = ContributionReel.plan(sample(), 215);
        long lastLand = p.cards().get(p.cards().size() - 1).landMs();
        assertTrue(p.totalStartMs() > lastLand);
        assertTrue(p.totalEndMs() > p.totalStartMs());
        assertTrue(p.outStartMs() > p.totalEndMs());
        assertTrue(p.endMs() >= p.outStartOf(p.cards().size() - 1) + ContributionReel.OUT_MS);
        assertTrue(p.endMs() < 9000, "сцена не затягивается: успеть до возврата в лобби");
    }

    @Test
    void emptyWhenNothingToShow() {
        assertTrue(ContributionReel.plan(List.of(new Item("heal", 0, 0)), 0).isEmpty());
        assertFalse(ContributionReel.plan(List.of(new Item("kill", 1, 10)), 10).isEmpty());
    }

    @Test
    void negativeOnlyHasNoTop() {
        Plan p = ContributionReel.plan(List.of(new Item("teamkill", 2, -40)), -40);
        assertFalse(p.cards().get(0).top(), "минус не «главный вклад»");
    }

    @Test
    void counterEasesToTarget() {
        assertEquals(0, ContributionReel.countAt(200, 0, 100, 1100));
        assertEquals(200, ContributionReel.countAt(200, 1100, 100, 1100));
        long mid = ContributionReel.countAt(200, 600, 100, 1100);
        assertTrue(mid > 100, "в середине уже больше половины (замедление к концу)");
        assertTrue(ContributionReel.countDuration(10) < ContributionReel.countDuration(5000));
        assertTrue(ContributionReel.countDuration(1_000_000) <= ContributionReel.TOTAL_MAX_MS);
    }
}
