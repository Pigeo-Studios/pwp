package com.pwp.coreclient.hub;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pwp.coreclient.hub.HubBento.Cell;
import com.pwp.coreclient.hub.HubBento.Size;
import java.util.List;
import org.junit.jupiter.api.Test;

class HubBentoTest {

    @Test
    void heroLeftThenSmallFillTheHole() {
        List<Cell> c = HubBento.pack(List.of(Size.HERO, Size.WIDE, Size.SMALL, Size.SMALL, Size.WIDE), 4);
        assertEquals(new Cell(0, 0, 2, 2), c.get(0));
        assertEquals(new Cell(2, 0, 2, 1), c.get(1));
        assertEquals(new Cell(2, 1, 1, 1), c.get(2));
        assertEquals(new Cell(3, 1, 1, 1), c.get(3));
        assertEquals(new Cell(0, 2, 2, 1), c.get(4));
        assertEquals(3, HubBento.rows(c));
    }

    @Test
    void noOverlapAndInsideGrid() {
        List<Size> sizes =
                List.of(Size.SMALL, Size.HERO, Size.WIDE, Size.SMALL, Size.HERO, Size.SMALL, Size.WIDE, Size.SMALL);
        for (int cols = 1; cols <= 5; cols++) {
            List<Cell> c = HubBento.pack(sizes, cols);
            boolean[][] grid = new boolean[HubBento.rows(c)][cols];
            for (Cell x : c) {
                assertTrue(x.col() + x.w() <= cols, "в сетке при " + cols);
                for (int r = x.row(); r < x.row() + x.h(); r++)
                    for (int k = x.col(); k < x.col() + x.w(); k++) {
                        assertFalse(grid[r][k], "наложение при " + cols);
                        grid[r][k] = true;
                    }
            }
        }
    }

    @Test
    void singleColumnFlattensEverything() {
        List<Cell> c = HubBento.pack(List.of(Size.HERO, Size.WIDE, Size.SMALL), 1);
        assertEquals(new Cell(0, 0, 1, 1), c.get(0));
        assertEquals(new Cell(0, 1, 1, 1), c.get(1));
        assertEquals(new Cell(0, 2, 1, 1), c.get(2));
    }

    @Test
    void searchAllWordsAnyCaseAndYo() {
        assertTrue(HubBento.matches("", "что угодно"));
        assertTrue(HubBento.matches("КАРТ", "Карта", "Точки, ФОБы"));
        assertTrue(HubBento.matches("фоб карт", "Карта", "Точки, ФОБы"));
        assertTrue(HubBento.matches("ежик", "Ёжик"));
        assertFalse(HubBento.matches("кейс", "Карта", "Точки"));
    }
}
