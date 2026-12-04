package com.pigeostudios.pwp.warfare.hud;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.pigeostudios.pwp.warfare.hud.CaptureBar.State;
import org.junit.jupiter.api.Test;

class CaptureBarTest {

    @Test
    void sidePrefersOwnerThenAttackerThenMemory() {
        assertEquals("RED", CaptureBar.side("RED", "BLUE", "BLUE"));
        assertEquals("BLUE", CaptureBar.side("NEUTRAL", "BLUE", "RED"));
        assertEquals("RED", CaptureBar.side("NEUTRAL", "NONE", "RED"));
        assertEquals("NONE", CaptureBar.side("NEUTRAL", "NONE", null));
        assertEquals("NONE", CaptureBar.side(null, null, ""));
    }

    @Test
    void progressSideKeepsVictimColorWhileNeutralizing() {
        // BLUE сбивает прогресс RED на нейтральной точке — полоса остаётся красной
        assertEquals("RED", CaptureBar.progressSide("NEUTRAL", "BLUE", -2, "NONE"));
        assertEquals("BLUE", CaptureBar.progressSide("NEUTRAL", "RED", -1, "NONE"));
        assertEquals("BLUE", CaptureBar.progressSide("NEUTRAL", "BLUE", 2, "RED"));
        assertEquals("RED", CaptureBar.progressSide("RED", "BLUE", -3, "BLUE"));
        assertEquals("RED", CaptureBar.progressSide("NEUTRAL", "NONE", 0, "RED"));
        assertEquals("NONE", CaptureBar.progressSide("NEUTRAL", "NONE", 0, null));
    }

    @Test
    void fillDirectionFollowsRate() {
        assertEquals(1, CaptureBar.fillDirection(2, false, false));
        assertEquals(-1, CaptureBar.fillDirection(-3, false, false));
        assertEquals(0, CaptureBar.fillDirection(0, false, false));
        assertEquals(0, CaptureBar.fillDirection(2, true, false));
        assertEquals(0, CaptureBar.fillDirection(-2, false, true));
    }

    @Test
    void arrowsGrowWithAdvantage() {
        assertEquals(0, CaptureBar.arrows(0));
        assertEquals(1, CaptureBar.arrows(1));
        assertEquals(1, CaptureBar.arrows(-2));
        assertEquals(2, CaptureBar.arrows(3));
        assertEquals(2, CaptureBar.arrows(-5));
        assertEquals(3, CaptureBar.arrows(6));
        assertEquals(3, CaptureBar.arrows(12));
    }

    @Test
    void arrowWaveRunsBackToFrontFasterWithAdvantage() {
        // перевес 1: период 900 мс, 3 шеврона — голова волны идёт от заднего (0) к переднему (2)
        float back = CaptureBar.arrowAlpha(0, 3, 225, 1);
        float front = CaptureBar.arrowAlpha(2, 3, 225, 1);
        org.junit.jupiter.api.Assertions.assertTrue(back > front);
        org.junit.jupiter.api.Assertions.assertTrue(
                CaptureBar.arrowAlpha(2, 3, 675, 1) > CaptureBar.arrowAlpha(0, 3, 675, 1));
        // перевес 8 — в 2,2 раза быстрее: через 409 мс волна уже прошла полный круг
        assertEquals(CaptureBar.arrowAlpha(1, 3, 0, 8), CaptureBar.arrowAlpha(1, 3, 409, 8), 1e-6);
        for (long t = 0; t < 2000; t += 37) {
            float a = CaptureBar.arrowAlpha(1, 3, t, 4);
            org.junit.jupiter.api.Assertions.assertTrue(a >= 0.4F && a <= 1F);
        }
    }

    @Test
    void signedPositionPutsBlueLeftRedRight() {
        assertEquals(-1F, CaptureBar.signed("BLUE", 1F), 1e-6);
        assertEquals(0.4F, CaptureBar.signed("RED", 0.4F), 1e-6);
        assertEquals(0F, CaptureBar.signed("NONE", 0.7F), 1e-6);
        assertEquals(1F, CaptureBar.signed("RED", 3F), 1e-6);
        assertEquals(0F, CaptureBar.signed("BLUE", Float.NaN), 1e-6);
        assertEquals(0F, CaptureBar.signed("BLUE", -1F), 1e-6);
    }

    @Test
    void attackerPullsMarkerToItsSide() {
        // BLUE захватывает нейтральную (rate>0) — к BLUE; BLUE сбивает RED-точку (rate<0) — тоже к BLUE
        assertEquals(-1, CaptureBar.direction("BLUE", 2));
        assertEquals(-1, CaptureBar.direction("BLUE", -1));
        assertEquals(1, CaptureBar.direction("RED", -3));
        assertEquals(0, CaptureBar.direction("RED", 0));
        assertEquals(0, CaptureBar.direction("NONE", 2));
        assertEquals(3, CaptureBar.strength(-3, 4));
        assertEquals(4, CaptureBar.strength(9, 4));
    }

    @Test
    void stateFollowsServerFlags() {
        assertEquals(State.LOCKED, CaptureBar.state("BLUE", 2, true, true));
        assertEquals(State.CONTESTED, CaptureBar.state("BLUE", 0, true, false));
        assertEquals(State.CAPTURING, CaptureBar.state("NEUTRAL", 1, false, false));
        assertEquals(State.SECURING, CaptureBar.state("RED", 1, false, false));
        assertEquals(State.NEUTRALIZING, CaptureBar.state("RED", -2, false, false));
        assertEquals(State.NEUTRALIZING, CaptureBar.state("NEUTRAL", -1, false, false));
        assertEquals(State.HELD, CaptureBar.state("BLUE", 0, false, false));
        assertEquals(State.NEUTRAL, CaptureBar.state("NEUTRAL", 0, false, false));
    }
}
