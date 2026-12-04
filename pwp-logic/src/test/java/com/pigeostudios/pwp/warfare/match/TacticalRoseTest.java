package com.pigeostudios.pwp.warfare.match;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pigeostudios.pwp.warfare.match.TacticalRose.Context;
import com.pigeostudios.pwp.warfare.match.TacticalRose.Item;
import java.util.List;
import org.junit.jupiter.api.Test;

class TacticalRoseTest {
    @Test
    void noTeamNoMenu() {
        assertTrue(TacticalRose.items(new Context(false, true, true, true, true, true))
                .isEmpty());
    }

    @Test
    void riflemanOnlyRequestsNoMarks() {
        // метки ставят только лидеры: стрелок не может поставить «враг здесь»
        assertEquals(List.of(Item.REQUESTS), TacticalRose.items(new Context(true, true, false, false, false, false)));
        assertTrue(TacticalRose.items(new Context(true, false, false, false, false, false))
                .isEmpty());
    }

    @Test
    void fireteamLeaderGivesOrdersButDoesNotBuild() {
        assertEquals(
                List.of(Item.SPOT, Item.REQUESTS, Item.ORDERS),
                TacticalRose.items(new Context(true, true, false, true, false, false)));
    }

    @Test
    void squadLeaderCommanderNearVehicleHasEverything() {
        assertEquals(
                List.of(Item.SPOT, Item.REQUESTS, Item.ORDERS, Item.BUILD, Item.VEHICLE, Item.COMMANDER),
                TacticalRose.items(new Context(true, true, true, false, true, true)));
    }

    @Test
    void squadLeaderHasRallyOrdersAndFobOnFirstRing() {
        // G_0252: у лидера ралли, враг и приказы — сразу на первом кольце; папки — стройка, запросы
        List<TacticalRose.Slot> ring = TacticalRose.ring(new Context(true, true, true, false, false, false));
        assertEquals(
                List.of(
                        TacticalRose.Slot.RALLY,
                        TacticalRose.Slot.SPOT,
                        TacticalRose.Slot.ORDER_BUILD,
                        TacticalRose.Slot.ORDER_MOVE,
                        TacticalRose.Slot.ORDER_DEFEND,
                        TacticalRose.Slot.ORDER_ATTACK,
                        TacticalRose.Slot.ORDER_CLEAR,
                        TacticalRose.Slot.REQUESTS,
                        TacticalRose.Slot.BUILD,
                        TacticalRose.Slot.FOB),
                ring);
        // ралли — первый слот (справа от 12 часов), ФОБ — последний (слева сверху), как радио у Squad
        assertEquals(TacticalRose.Slot.RALLY, ring.get(0));
        assertEquals(TacticalRose.Slot.FOB, ring.get(ring.size() - 1));
        assertTrue(TacticalRose.Slot.BUILD.folder() && TacticalRose.Slot.REQUESTS.folder());
        assertTrue(!TacticalRose.Slot.RALLY.folder() && !TacticalRose.Slot.ORDER_MOVE.folder());
        assertTrue(!TacticalRose.directRequests(new Context(true, true, true, false, false, false)));
    }

    @Test
    void commanderNearVehicleFitsTwelve() {
        List<TacticalRose.Slot> ring = TacticalRose.ring(new Context(true, true, true, false, true, true));
        assertEquals(12, ring.size());
        assertEquals(TacticalRose.Slot.values().length, ring.size());
    }

    @Test
    void fireteamLeaderOrdersWithoutBuild() {
        List<TacticalRose.Slot> ring = TacticalRose.ring(new Context(true, true, false, true, false, false));
        assertTrue(ring.contains(TacticalRose.Slot.ORDER_ATTACK) && ring.contains(TacticalRose.Slot.SPOT));
        assertTrue(!ring.contains(TacticalRose.Slot.RALLY) && !ring.contains(TacticalRose.Slot.BUILD));
        assertTrue(!ring.contains(TacticalRose.Slot.FOB));
    }

    @Test
    void riflemanGoesStraightToRequests() {
        assertTrue(TacticalRose.directRequests(new Context(true, true, false, false, false, false)));
        // у машины — два пункта, кольцо остаётся
        assertTrue(!TacticalRose.directRequests(new Context(true, true, false, false, false, true)));
        assertEquals(
                List.of(TacticalRose.Slot.REQUESTS, TacticalRose.Slot.VEHICLE),
                TacticalRose.ring(new Context(true, true, false, false, false, true)));
        // без отряда и без команды — пусто
        assertTrue(TacticalRose.ring(new Context(true, false, false, false, false, false))
                .isEmpty());
        assertTrue(TacticalRose.ring(new Context(false, true, true, true, true, true))
                .isEmpty());
    }

    @Test
    void requestParse() {
        assertEquals(TacticalRose.Request.MEDIC, TacticalRose.Request.parse("medic"));
        assertNull(TacticalRose.Request.parse("pizza"));
    }
}
