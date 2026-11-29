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

    @Test
    void artilleryFromMainLandsOnTarget() {
        StrikeArc a = StrikeArc.from(-1000, 70, -900, 200, 64, 300);
        assertEquals(-1000, a.x(0), 1e-9);
        assertEquals(70, a.y(0), 1e-9);
        assertEquals(200, a.x(a.ticks()), 1e-6);
        assertEquals(64, a.y(a.ticks()), 1e-6);
        assertEquals(300, a.z(a.ticks()), 1e-6);
        assertTrue(a.ticks() <= StrikeArc.ART_MAX_TICKS && a.ticks() >= StrikeArc.ART_MIN_TICKS);
        assertTrue(a.apexAboveStart() >= StrikeArc.ART_APEX_MIN - 1e-6, "высокая дуга от мейна");
    }

    @Test
    void casStartsAboveBuildings() {
        assertEquals(StrikeArc.CAS_MIN_Y - 64, StrikeArc.casStartUp(64), 1e-9);
        assertEquals(StrikeArc.CAS_START_UP, StrikeArc.casStartUp(250), 1e-9);
    }

    @Test
    void artilleryFromMainStartsAboveMainBuildings() {
        // мейн на Y 70 (здание до ~Y 100): мина стартует не ниже безопасной высоты и приходит ровно в цель
        StrikeArc a = StrikeArc.fromMain(-400, 70, 0, 300, 64, 50);
        assertTrue(a.y(0) >= StrikeArc.ART_SAFE_START_Y, "старт над мейном");
        assertEquals(300, a.x(a.ticks()), 1e-9);
        assertEquals(64, a.y(a.ticks()), 1e-6);
        assertEquals(50, a.z(a.ticks()), 1e-9);
        assertTrue(a.ticks() <= StrikeArc.ART_MAX_TICKS);
        // мейн на горе выше безопасной высоты — старт над ним
        assertEquals(253, StrikeArc.fromMain(0, 250, 0, 500, 64, 0).y(0), 1e-9);
    }
}
