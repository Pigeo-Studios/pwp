package com.pigeostudios.pwp.warfare.map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class PregenPlanTest {
    @Test
    void coversZoneFromCenterOutwards() {
        List<int[]> c = PregenPlan.chunks(-64, -64, 64, 64, 0, 0);
        assertEquals(8 * 8, c.size(), "128×128 блоков = 8×8 чанков");
        int[] first = c.get(0);
        assertTrue(Math.abs(first[0] + 0.5) <= 1 && Math.abs(first[1] + 0.5) <= 1, "первый — у центра");
        int[] last = c.get(c.size() - 1);
        assertTrue(Math.abs(last[0]) >= 3 && Math.abs(last[1]) >= 3, "последний — в углу");
    }

    @Test
    void negativeCoordinatesAndLimits() {
        List<int[]> c = PregenPlan.chunks(-17, -1, -16, 0, -16, 0);
        assertEquals(1, c.size());
        assertArrayEquals(new int[] {-2, -1}, c.get(0));
        assertTrue(PregenPlan.chunks(0, 0, 100_000, 100_000, 0, 0).isEmpty(), "гигантская зона — не прогружать");
        assertEquals(50, PregenPlan.percent(5, 10));
        assertEquals(100, PregenPlan.percent(0, 0));
    }
}
