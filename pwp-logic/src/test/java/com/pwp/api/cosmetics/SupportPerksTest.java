package com.pwp.api.cosmetics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class SupportPerksTest {
    private static SupportPerks.Motion ground(double speed) {
        return new SupportPerks.Motion(false, false, true, speed, 0);
    }

    @Test
    void tiersStack() {
        assertFalse(SupportPerks.trail(0));
        assertTrue(SupportPerks.trail(1));
        assertFalse(SupportPerks.flight(1));
        assertTrue(SupportPerks.flight(2));
        assertTrue(SupportPerks.trail(3));
        assertTrue(SupportPerks.flight(3));
        assertFalse(SupportPerks.wings(2));
        assertTrue(SupportPerks.wings(3));
    }

    @Test
    void visibilitySetting() {
        assertTrue(SupportPerks.visible(SupportPerks.Show.ALL, false));
        assertTrue(SupportPerks.visible(SupportPerks.Show.MINE, true));
        assertFalse(SupportPerks.visible(SupportPerks.Show.MINE, false));
        assertFalse(SupportPerks.visible(SupportPerks.Show.NONE, true));
        assertTrue(SupportPerks.visible(null, false));
    }

    @Test
    void trailOnlyWhenWalking() {
        assertFalse(SupportPerks.trailTick(0, 0.0, false));
        assertTrue(SupportPerks.trailTick(4, 0.1, false));
        assertFalse(SupportPerks.trailTick(2, 0.1, false));
        assertTrue(SupportPerks.trailTick(2, 0.3, false)); // бег — чаще
        assertFalse(SupportPerks.trailTick(4, 0.3, true)); // в полёте — шлейф, не след
        assertTrue(SupportPerks.contrail(1, 0.5, true));
        assertFalse(SupportPerks.contrail(1, 0.0, true));
        assertTrue(SupportPerks.contrail(6, 0.0, true));
        assertFalse(SupportPerks.contrail(6, 0.5, false));
    }

    @Test
    void wingTargetsByMotion() {
        assertEquals(SupportPerks.Wing.FOLDED, SupportPerks.Wing.targetSpread(ground(0)));
        assertTrue(SupportPerks.Wing.targetSpread(ground(0.25)) > SupportPerks.Wing.FOLDED);
        assertTrue(SupportPerks.Wing.targetSpread(new SupportPerks.Motion(false, true, true, 0, 0)) < 5);
        assertEquals(
                SupportPerks.Wing.OPEN,
                SupportPerks.Wing.targetSpread(new SupportPerks.Motion(true, false, false, 0.3, 0)));
        assertEquals(
                SupportPerks.Wing.SWEPT,
                SupportPerks.Wing.targetSpread(new SupportPerks.Motion(true, false, false, 0.3, -0.6)));
        // набор высоты машет сильнее, чем парение
        float climb = SupportPerks.Wing.targetFlapAmp(new SupportPerks.Motion(true, false, false, 0.2, 0.3));
        float glide = SupportPerks.Wing.targetFlapAmp(new SupportPerks.Motion(true, false, false, 0.2, 0));
        assertTrue(climb > glide);
        assertEquals(0F, SupportPerks.Wing.targetFlapAmp(new SupportPerks.Motion(false, true, true, 0, 0)));
    }

    @Test
    void wingSpringSettlesWithoutJumps() {
        SupportPerks.Wing w = new SupportPerks.Wing();
        SupportPerks.Motion fly = new SupportPerks.Motion(true, false, false, 0.3, 0);
        float prev = w.spread(1);
        float maxStep = 0;
        for (int i = 0; i < 60; i++) {
            w.tick(fly);
            maxStep = Math.max(maxStep, Math.abs(w.spread(1) - prev));
            prev = w.spread(1);
        }
        assertEquals(SupportPerks.Wing.OPEN, w.spread(1), 3F);
        assertTrue(maxStep < 25F, "рывок раскрытия " + maxStep);
        // приземлился — снова сложены
        for (int i = 0; i < 60; i++) w.tick(ground(0));
        assertEquals(SupportPerks.Wing.FOLDED, w.spread(1), 2F);
        assertTrue(Math.abs(w.flap(1)) <= 2F);
        // интерполяция между тиками — в пределах двух соседних значений
        w.tick(fly);
        float a = w.spread(0), b = w.spread(1), mid = w.spread(0.5F);
        assertTrue(mid >= Math.min(a, b) - 1e-3 && mid <= Math.max(a, b) + 1e-3);
    }
}
