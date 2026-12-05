package com.pigeostudios.pwp.warfare.training;

import static org.junit.jupiter.api.Assertions.*;

import com.pigeostudios.pwp.warfare.training.RangeTargets.Kind;
import com.pigeostudios.pwp.warfare.training.RangeTargets.Spec;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Мишени «Стрельбища»: челнок, ряд по умолчанию, округление дальности. */
class RangeTargetsTest {

    @Test
    void movingTargetShuttles() {
        Spec s = Spec.moving(0, 0, 40, 0, 4); // 4 блока/с, 10 с в одну сторону
        assertArrayEquals(new double[] {0, 0}, RangeTargets.positionAt(s, 0), 1e-9);
        assertArrayEquals(new double[] {20, 0}, RangeTargets.positionAt(s, 100), 1e-9);
        assertArrayEquals(new double[] {40, 0}, RangeTargets.positionAt(s, 200), 1e-9);
        assertArrayEquals(new double[] {20, 0}, RangeTargets.positionAt(s, 300), 1e-9);
        assertArrayEquals(new double[] {0, 0}, RangeTargets.positionAt(s, 400), 1e-9);
    }

    @Test
    void hullStaysPut() {
        Spec h = Spec.hull(5, 7, "TANK", 90F);
        assertArrayEquals(new double[] {5, 7}, RangeTargets.positionAt(h, 12345), 1e-9);
    }

    @Test
    void speedClamped() {
        assertEquals(RangeTargets.MAX_SPEED, Spec.moving(0, 0, 1, 0, 999).speed());
        assertEquals(RangeTargets.DEFAULT_SPEED, Spec.moving(0, 0, 1, 0, 0).speed());
    }

    @Test
    void defaultLaneAtRanges() {
        List<Spec> lane = RangeTargets.lane(0, 0, 0, 10); // огонь на юг (+z)
        assertEquals(RangeTargets.DEFAULT_RANGES.length + 1, lane.size());
        for (int i = 0; i < RangeTargets.DEFAULT_RANGES.length; i++) {
            Spec h = lane.get(i);
            assertEquals(Kind.HULL, h.kind());
            assertEquals(RangeTargets.DEFAULT_RANGES[i], h.z(), 1e-6);
            assertEquals(0, h.x(), 1e-6);
        }
        assertEquals("TANK", lane.get(2).vehicle());
        Spec m = lane.get(lane.size() - 1);
        assertEquals(Kind.MOVING, m.kind());
        assertEquals(150, m.z(), 1e-6);
        assertEquals(60, m.length(), 1e-6);
    }

    @Test
    void distanceRounded() {
        assertEquals(210, RangeTargets.roundedDistance(211.9));
        assertEquals(215, RangeTargets.roundedDistance(213));
        assertEquals(0, RangeTargets.roundedDistance(-4));
    }
}
