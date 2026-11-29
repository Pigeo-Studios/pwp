package com.pigeostudios.pwp.warfare.map;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class MapGridTest {
    @Test
    void squaresFromMapCorner() {
        // карта 1200 блоков с центром 0: угол −600 → начало сетки −600
        assertEquals("A1", MapGrid.kp(-599, -599, 0, 0, 1200));
        assertEquals("B1", MapGrid.kp(-299, -599, 0, 0, 1200));
        assertEquals("C3", MapGrid.kp(10, 10, 0, 0, 1200));
        assertEquals("AA1", MapGrid.kp(-600 + 26 * 300 + 1, -599, 0, 0, 1200));
    }

    @Test
    void keypadLikeSquad() {
        assertEquals("A1-7", MapGrid.kpKeypad(-599, -599, 0, 0, 1200), "верх-лево");
        assertEquals("A1-9", MapGrid.kpKeypad(-301, -599, 0, 0, 1200), "верх-право");
        assertEquals("A1-5", MapGrid.kpKeypad(-450, -450, 0, 0, 1200), "центр");
        assertEquals("A1-1", MapGrid.kpKeypad(-599, -301, 0, 0, 1200), "низ-лево");
        assertEquals("A1-3", MapGrid.kpKeypad(-301, -301, 0, 0, 1200), "низ-право");
    }
}
