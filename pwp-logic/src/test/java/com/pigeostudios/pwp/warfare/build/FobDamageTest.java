package com.pigeostudios.pwp.warfare.build;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class FobDamageTest {
    private static final int HP = 1000;

    @Test
    void explosionHurtsAndBulletsDoNothing() {
        float fpv = FobDamage.explosion(80, 5, 0, false); // FPV с зарядом ПГ впритык
        assertEquals(320F, fpv, 0.01F);
        assertTrue(FobDamage.explosion(300, 10, 0.5, false) >= HP, "C4 впритык сносит радио");
        assertEquals(
                0F,
                StructureFire.directHit(StructureFire.Target.FOB_RADIO, StructureFire.Caliber.SMALL_ARMS),
                "стрелковое рацию не берёт (Squad)");
    }

    @Test
    void falloffAndCover() {
        assertEquals(160F, FobDamage.explosion(80, 5, 3, false), 0.01F);
        assertEquals(0F, FobDamage.explosion(80, 5, 5, false));
        assertEquals(112F, FobDamage.explosion(80, 5, 0, true), 0.01F);
    }

    @Test
    void distanceToBlock() {
        assertEquals(0, FobDamage.distanceToBlock(10.5, 64.9, 10.5, 10, 64, 10), 1e-9);
        assertEquals(2, FobDamage.distanceToBlock(13, 64.5, 10.5, 10, 64, 10), 1e-9);
    }

    @Test
    void percentAndSync() {
        assertEquals(100, FobDamage.percent(0, HP));
        assertEquals(99, FobDamage.percent(2, HP));
        assertEquals(1, FobDamage.percent(999.5F, HP));
        assertEquals(0, FobDamage.percent(HP, HP));
        assertTrue(FobDamage.needsSync(0, 2, HP), "первое попадание видно сразу");
        assertFalse(FobDamage.needsSync(20, 22, HP), "каждая пуля пакет не шлёт");
        assertTrue(FobDamage.needsSync(40, 60, HP));
        assertTrue(FobDamage.needsSync(2, 0, HP), "полная починка видна сразу");
    }

    @Test
    void repairByShovel() {
        float taken = HP;
        for (int i = 0; i < FobDamage.REPAIR_TICKS; i++) taken = FobDamage.repair(taken, 1, HP);
        assertEquals(0F, taken, 0.5F);
    }
}
