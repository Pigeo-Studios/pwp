package com.pigeostudios.pwp.warfare.vehicles;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class DivisionParamsTest {
    @Test
    void zeroMeansDefault() {
        var p = Division.Params.NONE;
        assertTrue(p.isDefault());
        assertEquals(3, p.fobLimit(3));
        assertEquals(500, p.supplyDrop(500));
        assertEquals(800, p.mapTickets(800));
    }

    @Test
    void logisticsDivision() {
        var p = new Division.Params(6, 50, 0);
        assertEquals(6, p.fobLimit(3));
        assertEquals(550, p.supplyDrop(500));
        assertEquals(800, p.mapTickets(800));
        assertEquals(900, new Division.Params(0, 0, 900).mapTickets(800));
    }

    @Test
    void clampedAndRoundTrip() {
        var p = new Division.Params(99, -5, 999_999);
        assertEquals(Division.Params.MAX_FOBS, p.maxFobs());
        assertEquals(0, p.supplyBonus());
        assertEquals(Division.Params.MAX_START_TICKETS, p.startTickets());
        var d = new Division(
                "ukraine", "logistics", "Тыловая", Set.of(), Set.of(), List.of(), new Division.Params(6, 50, 0));
        var back = Division.fromJson(d.toJson(), new ArrayList<>());
        assertEquals(d.params(), back.params());
        // старый ответ core без полей — по умолчанию
        var old = d.toJson();
        old.remove("maxFobs");
        old.remove("supplyBonus");
        old.remove("startTickets");
        assertTrue(Division.fromJson(old, new ArrayList<>()).params().isDefault());
    }
}
