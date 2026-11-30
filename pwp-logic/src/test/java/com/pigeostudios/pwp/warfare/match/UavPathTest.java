package com.pigeostudios.pwp.warfare.match;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class UavPathTest {

    @Test
    void flatGroundGivesUnevenRingAtUsualHeight() {
        UavPath p = UavPath.scan(0, 0, 1.0, 2.0, (x, z) -> 64);
        double min = 1e9, max = 0;
        for (int t = 0; t < UavPath.TICKS; t++) {
            double r = Math.hypot(p.x(t), p.z(t));
            min = Math.min(min, r);
            max = Math.max(max, r);
            assertTrue(p.y(t) >= 102 && p.y(t) <= 102 + UavPath.WAVE, "высота " + p.y(t));
        }
        assertTrue(min >= UavPath.RADIUS - UavPath.WOBBLE && max <= UavPath.RADIUS + UavPath.WOBBLE);
        assertTrue(max - min > 2, "не идеальный круг");
    }

    @Test
    void climbsSmoothlyOverTower() {
        // башня 20×20 на восточной стороне кольца
        UavPath.Surface tower = (x, z) -> x >= 12 && x <= 32 && Math.abs(z) <= 10 ? 150 : 64;
        UavPath p = UavPath.scan(0, 0, 0.3, 4.0, tower);
        for (int t = 0; t < UavPath.TICKS; t++) {
            int bx = (int) Math.floor(p.x(t)), bz = (int) Math.floor(p.z(t));
            assertTrue(p.y(t) > tower.height(bx, bz) + 5, "влетает на тике " + t);
            assertTrue(Math.abs(p.y(t + 1) - p.y(t)) < 0.3, "рывок по высоте на тике " + t);
            assertTrue(Math.hypot(p.x(t + 1) - p.x(t), p.z(t + 1) - p.z(t)) < 0.8, "рывок по кругу на тике " + t);
        }
    }

    @Test
    void neverAboveCeiling() {
        UavPath p = UavPath.scan(0, 0, 0, 0, (x, z) -> 300);
        for (int t = 0; t < UavPath.TICKS; t++) assertEquals(CommanderRules.UAV_CEILING, p.y(t), 1e-6);
    }

    @Test
    void noseFollowsRoute() {
        UavPath p = UavPath.scan(0, 0, 1.0, 2.0, (x, z) -> 64);
        for (int t = 0; t < UavPath.TICKS; t += 25) {
            double yaw = Math.toRadians(p.yaw(t));
            double dx = p.x(t + 1) - p.x(t), dz = p.z(t + 1) - p.z(t);
            double len = Math.hypot(dx, dz);
            assertEquals(dx / len, -Math.sin(yaw), 1e-4);
            assertEquals(dz / len, Math.cos(yaw), 1e-4);
        }
    }
}
