package com.pigeostudios.pwp.warfare.match;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class SquadColumnTest {
    /** Лидер L; звено Б: лидер B, боец b; звено Ч: лидер C, боец c; без звена — a. */
    private static final SquadColumn.Squad S =
            new SquadColumn.Squad("L", List.of("L", "a", "B", "b", "C", "c"), "B", List.of("b"), "C", List.of("c"));

    @Test
    void leaderOnPlainMember() {
        assertEquals(
                List.of("promote", "set_bravo", "set_charlie", "add_bravo", "add_charlie", "kick", "disband"),
                SquadColumn.memberActions(S, "L", "a", false));
        // перетаскивание — без «распустить»
        assertEquals(
                List.of("promote", "set_bravo", "set_charlie", "add_bravo", "add_charlie", "kick"),
                SquadColumn.memberActions(S, "L", "a", true));
    }

    @Test
    void leaderSkipsNoOps() {
        // боец Б: в Б уже — нет «в Б», есть «убрать из звена»
        assertEquals(
                List.of("promote", "set_bravo", "set_charlie", "add_charlie", "remove_ft", "kick"),
                SquadColumn.memberActions(S, "L", "b", true));
        // лидер Б: уже командир Б — нет «командир Б»
        assertEquals(
                List.of("promote", "set_charlie", "add_charlie", "remove_ft", "kick"),
                SquadColumn.memberActions(S, "L", "B", true));
    }

    @Test
    void fireteamLeader() {
        assertEquals(List.of("pass_bravo", "add_bravo"), SquadColumn.memberActions(S, "B", "a", true));
        assertEquals(List.of("pass_bravo", "remove_ft"), SquadColumn.memberActions(S, "B", "b", true));
        assertEquals(
                List.of("pass_charlie", "add_charlie", "remove_ft"), SquadColumn.memberActions(S, "C", "b", false));
        // на лидера отряда командир звена ничего не делает
        assertTrue(SquadColumn.memberActions(S, "B", "L", true).isEmpty());
    }

    @Test
    void nothingForPlainMemberSelfOrStranger() {
        assertTrue(SquadColumn.memberActions(S, "a", "b", false).isEmpty());
        assertTrue(SquadColumn.memberActions(S, "L", "L", false).isEmpty());
        assertTrue(SquadColumn.memberActions(S, "X", "a", false).isEmpty());
        assertTrue(SquadColumn.memberActions(S, "L", "X", false).isEmpty());
        assertTrue(SquadColumn.memberActions(null, "L", "a", false).isEmpty());
    }

    @Test
    void rowMenu() {
        assertEquals(List.of("lock", "invite", "disband", "leave"), SquadColumn.rowMenu(true, true, false, true, 3, 9));
        assertEquals(
                List.of("unlock", "invite", "disband", "leave"), SquadColumn.rowMenu(true, true, true, true, 3, 9));
        assertEquals(List.of("leave"), SquadColumn.rowMenu(true, false, true, true, 3, 9));
        assertEquals(List.of("join"), SquadColumn.rowMenu(false, false, false, false, 3, 9));
        assertTrue(SquadColumn.rowMenu(false, false, true, false, 3, 9).isEmpty(), "закрыт");
        assertTrue(SquadColumn.rowMenu(false, false, false, false, 9, 9).isEmpty(), "полон");
        assertTrue(SquadColumn.rowMenu(false, false, false, true, 3, 9).isEmpty(), "уже в другом отряде");
    }

    @Test
    void unassignedSortedWithoutSquadMembersAndAnonymous() {
        List<String> allies = List.of("zed", "Bob", "?1", "", "alice", "L", "bob", "alice");
        assertEquals(
                List.of("alice", "Bob", "bob", "zed"),
                SquadColumn.unassigned(allies, List.of(List.of("L", "x"), List.of("y"))));
        assertTrue(SquadColumn.unassigned(List.of(), List.of()).isEmpty());
    }

    @Test
    void invite() {
        assertTrue(SquadColumn.canInvite(true, "L", "a"));
        assertFalse(SquadColumn.canInvite(false, "a", "b"));
        assertFalse(SquadColumn.canInvite(true, "L", "L"));
    }

    @Test
    void dragZones() {
        assertFalse(SquadColumn.dragStarted(10, 10, 12, 13));
        assertTrue(SquadColumn.dragStarted(10, 10, 15, 10));
        // 6 зон в 120 px, предел 30 → по 20
        assertEquals(20, SquadColumn.bandH(120, 6, 10, 30));
        assertEquals(30, SquadColumn.bandH(600, 6, 10, 30));
        assertEquals(10, SquadColumn.bandH(30, 6, 10, 30));
        assertEquals(0, SquadColumn.bandH(100, 0, 10, 30));
        assertEquals(0, SquadColumn.zoneAt(100, 220, 20, 6, 100));
        assertEquals(5, SquadColumn.zoneAt(100, 220, 20, 6, 219.5));
        assertEquals(-1, SquadColumn.zoneAt(100, 220, 20, 6, 99));
        assertEquals(-1, SquadColumn.zoneAt(100, 220, 20, 6, 220));
        // полоса за краем колонки не ловится
        assertEquals(-1, SquadColumn.zoneAt(100, 150, 20, 6, 145));
        assertEquals(1, SquadColumn.zoneAt(100, 150, 20, 6, 125));
        // под последней зоной — мимо
        assertEquals(-1, SquadColumn.zoneAt(100, 400, 20, 3, 170));
    }
}
