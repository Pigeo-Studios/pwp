package com.pwp.coreclient.ui.layout;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

/** Шкала из трёх отрезков 1 : 3 : 9, как «100m · 300m · 900m» у Squad. */
class MapScaleBarTest {

    @Test
    void threeSegmentsRatioThreeWithinMax() {
        for (double bpp : new double[] {0.25, 0.5, 1, 2, 4, 8, 16}) {
            List<MapScaleBar.Segment> s = MapScaleBar.segments(bpp, 110, 4);
            assertFalse(s.isEmpty(), "bpp " + bpp);
            for (int i = 0; i < s.size(); i++) {
                assertTrue(s.get(i).px() <= 110, "bpp " + bpp + ": отрезок длиннее предела");
                if (i > 0) assertEquals(s.get(i - 1).meters() * 3, s.get(i).meters());
            }
        }
    }

    @Test
    void squadLikeValues() {
        // 1 блок на пиксель, предел 110 px → 10 · 30 · 90 м
        assertEquals(
                List.of(
                        new MapScaleBar.Segment(10, 10),
                        new MapScaleBar.Segment(30, 30),
                        new MapScaleBar.Segment(90, 90)),
                MapScaleBar.segments(1, 110, 4));
        // 8 блоков на пиксель → 100 · 300 · 900 м (13, 38, 113 > 110 → основа 50: 50 · 150 · 450)
        var s = MapScaleBar.segments(8, 110, 4);
        assertEquals(50, s.get(0).meters());
        assertEquals(3, s.size());
        assertEquals(
                List.of(100, 300, 900),
                MapScaleBar.segments(8, 120, 4).stream()
                        .map(MapScaleBar.Segment::meters)
                        .toList());
    }

    @Test
    void tooShortDropped() {
        // крупный зум, предел мал: самая короткая основа 5 м не влезает втрое — длинные отбрасываются
        var s = MapScaleBar.segments(0.05, 110, 4);
        assertTrue(s.size() < 3);
        assertTrue(s.stream().allMatch(x -> x.px() <= 110));
        assertTrue(MapScaleBar.segments(0, 110, 4).isEmpty());
        assertTrue(MapScaleBar.segments(1, 0, 4).isEmpty());
    }

    @Test
    void kmLabels() {
        assertEquals("1.5", MapScaleBar.km(1500));
        assertEquals("2", MapScaleBar.km(2000));
        assertTrue(MapScaleBar.inKm(1000));
        assertFalse(MapScaleBar.inKm(900));
    }
}
