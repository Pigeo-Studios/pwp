package com.pigeostudios.pwp.warfare.match;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class StrikeArcTest {
    @Test
    void artilleryLandsOnTargetFromMainSide() {
        // мейн на западе (−X) — снаряд летит на восток и приходит ровно в цель
        StrikeArc a = StrikeArc.plan(
                100,
                64,
                -50,
                1,
                0,
                StrikeArc.ART_SPEED_H,
                StrikeArc.ART_START_UP,
                StrikeArc.ART_GRAVITY,
                StrikeArc.ART_TICKS);
        assertTrue(a.sx() < 100, "старт со стороны мейна");
        assertEquals(100, a.x(a.ticks()), 1e-9);
        assertEquals(64, a.y(a.ticks()), 1e-9);
        assertEquals(-50, a.z(a.ticks()), 1e-9);
        assertTrue(a.apexAboveStart() > 40, "высокая дуга, прилёт видно");
        assertTrue(a.vy(a.ticks()) < -2, "в конце — круто вниз");
    }

    @Test
    void casRocketsDiveStraight() {
        double[] dir = StrikeArc.dirOfAzimuth(90); // заход с запада на восток
        assertEquals(1, dir[0], 1e-9);
        assertEquals(0, dir[1], 1e-9);
        StrikeArc r = StrikeArc.plan(
                0, 70, 0, dir[0], dir[1], StrikeArc.CAS_SPEED_H, StrikeArc.CAS_START_UP, 0, StrikeArc.CAS_TICKS);
        assertEquals(70 + StrikeArc.CAS_START_UP, r.y(0), 1e-9);
        assertEquals(70, r.y(r.ticks()), 1e-9);
        assertEquals(0, r.apexAboveStart(), 1e-9);
        assertEquals(r.vy(0), r.vy(r.ticks()), 1e-9, "прямая");
    }

    @Test
    void zeroDirectionFallsBackToNorth() {
        StrikeArc a = StrikeArc.plan(0, 64, 0, 0, 0, 1, 10, 0.05, 20);
        assertEquals(0, a.x(20), 1e-9);
        assertEquals(0, a.z(20), 1e-9);
        assertTrue(a.sz() < 0);
    }
}
