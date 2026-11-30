package com.pigeostudios.pwp.warfare.match;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class VictoryDegreeTest {
    private static final int UNL = 9999;

    @Test
    void thresholdsOf800() {
        assertEquals(VictoryDegree.PYRRHIC, VictoryDegree.of(0, 800, UNL));
        assertEquals(VictoryDegree.PYRRHIC, VictoryDegree.of(50, 800, UNL));
        assertEquals(VictoryDegree.MARGINAL, VictoryDegree.of(51, 800, UNL));
        assertEquals(VictoryDegree.MARGINAL, VictoryDegree.of(100, 800, UNL));
        assertEquals(VictoryDegree.DECISIVE, VictoryDegree.of(101, 800, UNL));
        assertEquals(VictoryDegree.DECISIVE, VictoryDegree.of(300, 800, UNL));
        assertEquals(VictoryDegree.CRUSHING, VictoryDegree.of(301, 800, UNL));
        assertEquals(VictoryDegree.CRUSHING, VictoryDegree.of(800, 800, UNL));
    }

    @Test
    void sharesNotNumbersInSmallModes() {
        // «Стычка»/«Плацдарм»: 200 тикетов — те же доли
        assertEquals(VictoryDegree.PYRRHIC, VictoryDegree.of(12, 200, UNL));
        assertEquals(VictoryDegree.MARGINAL, VictoryDegree.of(25, 200, UNL));
        assertEquals(VictoryDegree.DECISIVE, VictoryDegree.of(75, 200, UNL));
        assertEquals(VictoryDegree.CRUSHING, VictoryDegree.of(76, 200, UNL));
    }

    @Test
    void unknownStartOrUnlimitedHasNoDegree() {
        assertEquals(VictoryDegree.NONE, VictoryDegree.of(100, 0, UNL));
        assertEquals(VictoryDegree.NONE, VictoryDegree.of(100, -5, UNL));
        assertEquals(VictoryDegree.NONE, VictoryDegree.of(9999, 9999, UNL));
    }

    @Test
    void ticketsAboveStartAreCrushing() {
        // Invasion: защитник получает тикеты за точки — доля больше 1
        assertEquals(VictoryDegree.CRUSHING, VictoryDegree.of(1200, 800, UNL));
    }

    @Test
    void codeRoundTrip() {
        for (VictoryDegree d : VictoryDegree.values()) assertEquals(d, VictoryDegree.fromCode(d.code()));
        assertEquals(VictoryDegree.NONE, VictoryDegree.fromCode("garbage"));
        assertEquals(VictoryDegree.NONE, VictoryDegree.fromCode(null));
    }
}
