package com.pigeostudios.pwp.warfare.vehicles;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class PadReserveTest {
    private static final List<Integer> SQUADS = List.of(1, 2, 4);

    @Test
    void commanderCyclesSquads() {
        assertEquals(1, PadReserve.click(0, SQUADS, true, 9, true, 0).squad());
        assertEquals(2, PadReserve.click(1, SQUADS, true, 9, true, 0).squad());
        assertEquals(4, PadReserve.click(2, SQUADS, true, 9, true, 0).squad());
        assertEquals(0, PadReserve.click(4, SQUADS, true, 9, true, 0).squad());
        // отряд распался — начать сначала
        assertEquals(1, PadReserve.click(3, SQUADS, true, 9, true, 0).squad());
    }

    @Test
    void leaderTogglesOwnSquadOnly() {
        assertEquals(2, PadReserve.click(0, SQUADS, false, 2, true, 0).squad());
        assertEquals(0, PadReserve.click(2, SQUADS, false, 2, true, 0).squad());
        assertTrue(PadReserve.click(1, SQUADS, false, 2, true, 0).denied());
        assertTrue(PadReserve.click(0, SQUADS, false, 2, false, 0).denied());
        assertTrue(PadReserve.click(0, SQUADS, false, 2, true, VehicleClaim.MAX_PER_SQUAD)
                .denied());
        // резерв распавшегося отряда лидер перехватывает
        assertEquals(2, PadReserve.click(3, SQUADS, false, 2, true, 0).squad());
    }
}
