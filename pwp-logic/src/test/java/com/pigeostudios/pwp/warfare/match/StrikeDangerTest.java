package com.pigeostudios.pwp.warfare.match;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Свои в зоне удара командира: {@link ArtilleryPlan.Zone#contains} и {@link CommanderRules#nearAny}. */
class StrikeDangerTest {

    @Test
    void circleWithMargin() {
        ArtilleryPlan.Zone z = ArtilleryPlan.Zone.circle(0, 0, 30);
        assertTrue(z.contains(0, 0, 0));
        assertTrue(z.contains(30, 0, 0));
        assertFalse(z.contains(31, 0, 0));
        assertTrue(z.contains(37, 0, ArtilleryPlan.DANGER_MARGIN), "осколки за краем");
        assertFalse(z.contains(0, 39, ArtilleryPlan.DANGER_MARGIN));
    }

    @Test
    void rectangleAlongDirection() {
        // с юга на север: начало (0,0), конец (0,-60), ширина 20
        ArtilleryPlan.Zone z = ArtilleryPlan.Zone.rect(0, 0, 0, -60, 20);
        assertTrue(z.contains(0, -30, 0));
        assertTrue(z.contains(10, -59, 0), "угол");
        assertFalse(z.contains(11, -30, 0), "сбоку за шириной");
        assertFalse(z.contains(0, 5, 0), "позади начала");
        assertTrue(z.contains(0, 5, ArtilleryPlan.DANGER_MARGIN));
        assertFalse(z.contains(0, -70, ArtilleryPlan.DANGER_MARGIN), "дальше конца с запасом");
    }

    @Test
    void creepIsCheckedLikeRectangle() {
        ArtilleryPlan.Zone z = ArtilleryPlan.Zone.creep(0, 0, 100, 0, 20);
        assertTrue(z.contains(99, 0, 0));
        assertFalse(z.contains(50, 15, 0));
    }

    @Test
    void casLineRadius() {
        double[][] line = CommanderRules.casLine(0, 0, 0, 25, 6);
        assertTrue(CommanderRules.nearAny(line, CommanderRules.CAS_DANGER_RADIUS, 0, -25));
        assertTrue(CommanderRules.nearAny(line, CommanderRules.CAS_DANGER_RADIUS, 6, 0));
        assertFalse(CommanderRules.nearAny(line, CommanderRules.CAS_DANGER_RADIUS, 15, 0), "в стороне от захода");
        assertFalse(CommanderRules.nearAny(null, 10, 0, 0));
    }
}
