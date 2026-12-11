package com.pigeostudios.pwp.warfare.match;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class ArtilleryPlanTest {
    @Test
    void phasesFollowShots() {
        var p = ArtilleryPlan.phase(0);
        assertEquals(ArtilleryPlan.Stage.RANGING, p.stage());
        assertEquals(141, p.ticksLeft());
        // последний пристрелочный (140) — ещё пристрелка, дальше тишина до первого залпа (240)
        assertEquals(ArtilleryPlan.Stage.RANGING, ArtilleryPlan.phase(140).stage());
        var silence = ArtilleryPlan.phase(141);
        assertEquals(ArtilleryPlan.Stage.SILENCE, silence.stage());
        assertEquals(1, silence.salvo());
        assertEquals(240 - 141, silence.ticksLeft());
        for (int t = 0; t <= ArtilleryPlan.TOTAL_TICKS; t++) {
            var s = ArtilleryPlan.shotAt(t);
            if (s == null || s.kind() != ArtilleryPlan.Kind.SALVO) continue;
            var ph = ArtilleryPlan.phase(t);
            assertEquals(ArtilleryPlan.Stage.SALVO, ph.stage(), "t=" + t);
            assertEquals(s.salvo() + 1, ph.salvo());
        }
        assertEquals(
                ArtilleryPlan.Stage.DONE,
                ArtilleryPlan.phase(ArtilleryPlan.TOTAL_TICKS).stage());
    }

    @Test
    void scheduleRangingSilenceSalvos() {
        List<Integer> ranging = new ArrayList<>();
        List<List<Integer>> salvos = List.of(new ArrayList<>(), new ArrayList<>(), new ArrayList<>());
        for (int t = 0; t <= ArtilleryPlan.TOTAL_TICKS; t++) {
            var s = ArtilleryPlan.shotAt(t);
            if (s == null) continue;
            if (s.kind() == ArtilleryPlan.Kind.RANGING) ranging.add(t);
            else salvos.get(s.salvo()).add(t);
        }
        assertEquals(List.of(100, 120, 140), ranging);
        // 5 с тишины после пристрелки
        assertEquals(140 + 100, salvos.get(0).get(0));
        for (List<Integer> v : salvos) {
            assertEquals(ArtilleryPlan.SALVO_SHELLS, v.size());
            assertTrue(v.get(v.size() - 1) - v.get(0) < ArtilleryPlan.SALVO_TICKS);
        }
        // залп 15 с, пауза 10 с: начала залпов через 25 с
        assertEquals(500, salvos.get(1).get(0) - salvos.get(0).get(0));
        assertEquals(500, salvos.get(2).get(0) - salvos.get(1).get(0));
        assertEquals(3 + 3 * 12, ArtilleryPlan.totalShells());
        assertNull(ArtilleryPlan.shotAt(99));
        assertNull(ArtilleryPlan.shotAt(ArtilleryPlan.TOTAL_TICKS + 25));
    }

    @Test
    void sizesClamped() {
        assertEquals(20, ArtilleryPlan.Zone.circle(0, 0, 5).size());
        assertEquals(40, ArtilleryPlan.Zone.circle(0, 0, 90).size());
        var shortRect = ArtilleryPlan.Zone.rect(0, 0, 10, 0, 5);
        assertEquals(40, shortRect.length(), 1e-9);
        assertEquals(15, shortRect.size());
        assertEquals(40, shortRect.ex(), 1e-9); // продлён по направлению
        var longRect = ArtilleryPlan.Zone.rect(0, 0, 0, 500, 99);
        assertEquals(120, longRect.length(), 1e-9);
        assertEquals(40, longRect.size());
        var noDir = ArtilleryPlan.Zone.rect(5, 5, 5, 5, 20);
        assertEquals(5 - 40, noDir.ez(), 1e-9); // на север
    }

    @Test
    void circleShellsInsideAndRangingCloser() {
        var z = ArtilleryPlan.Zone.circle(100, 100, 30);
        var ranging = new ArtilleryPlan.Shot(ArtilleryPlan.Kind.RANGING, -1, 0);
        var salvo = new ArtilleryPlan.Shot(ArtilleryPlan.Kind.SALVO, 0, 3);
        for (double u = 0; u <= 1.0; u += 0.1) {
            double[] p = z.point(salvo, u, u * 0.7);
            assertTrue(Math.hypot(p[0] - 100, p[1] - 100) <= 30 + 1e-9);
            double[] r = z.point(ranging, u, u * 0.3);
            assertTrue(Math.hypot(r[0] - 100, r[1] - 100) <= 15 + 1e-9);
        }
    }

    @Test
    void rectFireWalksFromStartToEnd() {
        var z = ArtilleryPlan.Zone.rect(0, 0, 0, 120, 20); // на юг (+Z)
        double prev = -1;
        for (int i = 0; i < ArtilleryPlan.SALVO_SHELLS; i++) {
            double[] p = z.point(new ArtilleryPlan.Shot(ArtilleryPlan.Kind.SALVO, 0, i), 0.5, 0.5);
            assertTrue(p[1] > prev);
            assertEquals(0, p[0], 1e-9); // по оси при u2=0.5
            prev = p[1];
        }
        double[] side = z.point(new ArtilleryPlan.Shot(ArtilleryPlan.Kind.SALVO, 0, 0), 0, 1);
        assertEquals(10, Math.abs(side[0]), 1e-9); // полширины
        double[] rng = z.point(new ArtilleryPlan.Shot(ArtilleryPlan.Kind.RANGING, -1, 0), 1, 0.5);
        assertTrue(rng[1] <= 0.15 * 120 + 1e-9); // пристрелка у начала
    }

    @Test
    void outlineCoversArea() {
        var c = ArtilleryPlan.Zone.circle(0, 0, 30).outline();
        assertEquals(13, c.length);
        double far = 0;
        for (double[] p : c) far = Math.max(far, Math.hypot(p[0], p[1]));
        assertEquals(30, far, 1e-9);
        var r = ArtilleryPlan.Zone.rect(0, 0, 100, 0, 20);
        assertEquals(9, r.outline().length);
        assertEquals(4, r.corners().length);
        assertNotNull(r.corners()[0]);
        assertEquals(0, ArtilleryPlan.Zone.circle(0, 0, 30).corners().length);
    }

    @Test
    void creepingBarrageStepsForwardEachSalvo() {
        // на восток 90 блоков, ширина 20: залп s — своя треть длины
        var z = ArtilleryPlan.Zone.creep(0, 0, 90, 0, 20);
        assertEquals(ArtilleryPlan.CREEP, z.shape());
        assertEquals(90, z.length(), 1e-9);
        for (int s = 0; s < ArtilleryPlan.SALVOS; s++) {
            for (double u : new double[] {0, 0.5, 0.999}) {
                double[] pt = z.point(new ArtilleryPlan.Shot(ArtilleryPlan.Kind.SALVO, s, 3), u, 0.5);
                assertTrue(pt[0] >= s * 30 - 1e-9 && pt[0] <= (s + 1) * 30 + 1e-9, "залп " + s + ": " + pt[0]);
                assertEquals(0, pt[1], 1e-9);
            }
        }
        // пристрелка — у самого начала первой полосы
        double[] r = z.point(new ArtilleryPlan.Shot(ArtilleryPlan.Kind.RANGING, -1, 0), 1, 0.5);
        assertTrue(r[0] <= 5, "пристрелка: " + r[0]);
        // поперёк — в пределах ширины
        double[] side = z.point(new ArtilleryPlan.Shot(ArtilleryPlan.Kind.SALVO, 1, 0), 0.5, 1);
        assertEquals(10, Math.abs(side[1]), 1e-9);
    }

    @Test
    void creepLengthClampedAndOutlineCoversWholeStrip() {
        assertEquals(
                ArtilleryPlan.CREEP_LENGTH_MIN,
                ArtilleryPlan.Zone.creep(0, 0, 10, 0, 20).length(),
                1e-9);
        assertEquals(
                ArtilleryPlan.CREEP_LENGTH_MAX,
                ArtilleryPlan.Zone.creep(0, 0, 0, 500, 20).length(),
                1e-9);
        var z = ArtilleryPlan.Zone.creep(0, 0, 0, -100, 20);
        double maxAlong = 0;
        for (double[] pt : z.outline()) maxAlong = Math.max(maxAlong, -pt[1]);
        assertEquals(100, maxAlong, 1e-9); // запрет по мейнам — по всей полосе, не только по первой трети
        assertEquals(ArtilleryPlan.SALVOS - 1, z.bandEdges().length);
        assertEquals(4, z.corners().length);
        assertEquals(0, ArtilleryPlan.Zone.rect(0, 0, 50, 0, 20).bandEdges().length);
    }

    @Test
    void shapesCycleAndValidate() {
        assertEquals(ArtilleryPlan.RECT, ArtilleryPlan.nextShape(ArtilleryPlan.CIRCLE));
        assertEquals(ArtilleryPlan.CREEP, ArtilleryPlan.nextShape(ArtilleryPlan.RECT));
        assertEquals(ArtilleryPlan.CIRCLE, ArtilleryPlan.nextShape(ArtilleryPlan.CREEP));
        assertTrue(ArtilleryPlan.validShape(ArtilleryPlan.CREEP));
        assertFalse(ArtilleryPlan.validShape((byte) 7));
        assertTrue(ArtilleryPlan.linear(ArtilleryPlan.CREEP));
        assertFalse(ArtilleryPlan.linear(ArtilleryPlan.CIRCLE));
        assertEquals(
                ArtilleryPlan.CREEP,
                ArtilleryPlan.Zone.of(ArtilleryPlan.CREEP, 0, 0, 80, 0, 20).shape());
        assertEquals(
                ArtilleryPlan.CIRCLE,
                ArtilleryPlan.Zone.of((byte) 9, 0, 0, 0, 0, 30).shape());
    }
}
