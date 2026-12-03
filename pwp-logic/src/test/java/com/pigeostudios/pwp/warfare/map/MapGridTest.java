package com.pigeostudios.pwp.warfare.map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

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

    @Test
    void outsideMapHasNoSquare() {
        // «Разминка» Такмачки: центр (310, −180), 1100 блоков; курсор левее карты давал «?3» на карте деплоя
        assertFalse(MapGrid.contains(-300, -100, 310, -180, 1100));
        assertEquals("?", MapGrid.column(-1));
        assertTrue(MapGrid.contains(-240, -730, 310, -180, 1100), "левый верхний угол — внутри");
        assertFalse(MapGrid.contains(860, -180, 310, -180, 1100), "правый край не входит");
        assertFalse(MapGrid.contains(310, 400, 310, -180, 1100), "ниже карты");
        // внутри карты квадрат всегда «нормальный»: колонка от A, строка от 1
        for (double x = -240; x < 860; x += 37) {
            for (double z = -730; z < 370; z += 41) {
                assertTrue(MapGrid.contains(x, z, 310, -180, 1100));
                String kp = MapGrid.kp(x, z, 310, -180, 1100);
                assertFalse(kp.startsWith("?") || kp.endsWith("0") && !kp.endsWith("10"), kp);
            }
        }
        assertTrue(MapGrid.contains(1e6, 1e6, 0, 0, 0), "карта не пришла — как раньше");
    }
}
