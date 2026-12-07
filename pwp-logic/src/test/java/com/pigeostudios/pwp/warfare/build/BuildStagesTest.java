package com.pigeostudios.pwp.warfare.build;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class BuildStagesTest {
    @Test
    void blueprintStaysHologramUntilFirstShovelHit() {
        assertEquals(BuildStages.BLUEPRINT, BuildStages.building(0, 2400));
        assertEquals(BuildStages.FRAME, BuildStages.building(1, 2400));
        assertEquals(BuildStages.FRAME, BuildStages.building(1199, 2400));
        assertEquals(BuildStages.FULL, BuildStages.building(1200, 2400));
    }

    @Test
    void dismantlingGoesBackInThirds() {
        assertEquals(BuildStages.FULL, BuildStages.dismantling(0, 2400));
        assertEquals(BuildStages.FULL, BuildStages.dismantling(799, 2400));
        assertEquals(BuildStages.FRAME, BuildStages.dismantling(800, 2400));
        assertEquals(BuildStages.BLUEPRINT, BuildStages.dismantling(1600, 2400));
        // колючка: 1200, как было в её тике (400 / 800)
        assertEquals(BuildStages.FRAME, BuildStages.dismantling(400, 1200));
        assertEquals(BuildStages.BLUEPRINT, BuildStages.dismantling(800, 1200));
    }

    @Test
    void stopsWorkingOnceFirstStageIsDismantled() {
        assertTrue(BuildStages.operational(true, 0, 2400));
        assertTrue(BuildStages.operational(true, 799, 2400)); // вид ещё целый — работает
        assertFalse(BuildStages.operational(true, 800, 2400)); // первая стадия снята — ни спавна, ни пополнения
        assertFalse(BuildStages.operational(false, 0, 2400)); // недострой не работает
        // досыпали обратно ниже трети — снова работает
        assertTrue(BuildStages.operational(true, 700, 2400));
    }

    @Test
    void operationalByBlockState() {
        assertTrue(BuildStages.operational(true, BuildStages.FULL));
        assertFalse(BuildStages.operational(true, BuildStages.FRAME));
        assertFalse(BuildStages.operational(true, BuildStages.BLUEPRINT));
        assertFalse(BuildStages.operational(false, BuildStages.FULL));
    }

    @Test
    void syncsOnlyWhileWorking() {
        assertTrue(BuildStages.shouldSync(10, true, false));
        assertFalse(BuildStages.shouldSync(11, true, false));
        assertFalse(BuildStages.shouldSync(10, false, false)); // брошенный недострой не шлёт каждый тик
        assertTrue(BuildStages.shouldSync(11, false, true));
    }

    @Test
    void smoothCatchesUpWithoutSteps() {
        float shown = 0.40F;
        float next = BuildStages.smooth(shown, 0.42F, 1F / 60F);
        assertTrue(next > shown && next < 0.42F);
        assertEquals(0.42F, BuildStages.smooth(0.4199F, 0.42F, 1F / 60F), 1e-6);
        assertEquals(0.9F, BuildStages.smooth(0.1F, 0.9F, 1F / 60F), 1e-6); // другая постройка — сразу
        assertEquals(0.5F, BuildStages.smooth(-1F, 0.5F, 1F / 60F), 1e-6);
        assertEquals(0.5F, BuildStages.smooth(0.45F, 0.5F, 1F), 1e-6); // длинный кадр — догоняет полностью
    }
}
