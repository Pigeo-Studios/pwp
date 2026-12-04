package com.pigeostudios.pwp.warfare.hud;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

/** Порядок бойцов в списке отряда HUD: лидер, без звена, «Браво», «Чарли»; без дублей при битых данных. */
class SquadListOrderTest {
    @Test
    void leaderThenSquadThenFireteams() {
        List<SquadListOrder.Entry> e = SquadListOrder.order(
                "Lead",
                List.of("A", "Lead", "B1", "C1", "B2", "Me"),
                "B2",
                List.of("B1", "B2"),
                "",
                List.of("C1"),
                "Me");
        assertEquals(
                List.of("Lead", "A", "Me", "B2", "B1", "C1"),
                e.stream().map(SquadListOrder.Entry::name).toList());
        assertEquals(SquadListOrder.Group.LEAD, e.get(0).group());
        assertTrue(e.get(0).lead());
        assertTrue(e.get(2).self());
        assertEquals(SquadListOrder.Group.BRAVO, e.get(3).group());
        assertTrue(e.get(3).lead(), "лидер звена — первым в звене");
        assertEquals(SquadListOrder.Group.CHARLIE, e.get(5).group());
    }

    @Test
    void brokenDataNoDuplicatesAndNoStrangers() {
        // боец в двух звеньях, лидер звена не в отряде, лидер отряда пуст
        List<SquadListOrder.Entry> e =
                SquadListOrder.order("", List.of("X", "Y"), "Ghost", List.of("X"), "", List.of("X", "Y"), "Y");
        assertEquals(
                List.of("X", "Y"), e.stream().map(SquadListOrder.Entry::name).toList());
        assertEquals(SquadListOrder.Group.BRAVO, e.get(0).group());
        assertEquals(SquadListOrder.Group.CHARLIE, e.get(1).group());
    }
}
