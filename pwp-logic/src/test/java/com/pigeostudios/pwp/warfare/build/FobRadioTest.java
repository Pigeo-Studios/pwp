package com.pigeostudios.pwp.warfare.build;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class FobRadioTest {
    @Test
    void wearSumsDiggingAndFire() {
        assertEquals(0F, FobRadio.wear(0, 2400, 100), 1e-6);
        assertEquals(0.25F, FobRadio.wear(600, 2400, 100), 1e-6);
        assertEquals(0.5F, FobRadio.wear(600, 2400, 75), 1e-6);
        assertEquals(1F, FobRadio.wear(2400, 2400, 50), 1e-6); // не больше 1
        assertEquals(1F, FobRadio.wear(0, 2400, 0), 1e-6);
    }

    @Test
    void spawnOffBelowSeventyFivePercent() {
        assertTrue(FobRadio.spawnAllowed(true, false, 0F));
        assertTrue(FobRadio.spawnAllowed(true, false, 0.25F)); // ровно 75 % — ещё можно
        assertFalse(FobRadio.spawnAllowed(true, false, 0.26F));
        assertFalse(FobRadio.spawnAllowed(true, true, 0F)); // горит — нельзя
        assertFalse(FobRadio.spawnAllowed(false, false, 0F)); // недострой
        // отстроили — снова можно
        assertTrue(FobRadio.spawnAllowed(true, false, FobRadio.wear(500, 2400, 100)));
    }

    @Test
    void bleedLastsSeventyFiveSecondsAndCanBeSaved() {
        long now = 1000;
        long until = FobRadio.bleedUntil(now);
        assertEquals(75, FobRadio.secondsLeft(now, until));
        assertEquals(1, FobRadio.secondsLeft(until - 1, until));
        assertEquals(0, FobRadio.secondsLeft(until, until));
        assertTrue(FobRadio.atZero(1F));
        assertFalse(FobRadio.saved(0.9F));
        assertTrue(FobRadio.saved(0.75F));
        assertFalse(FobRadio.enemyMayDig(true));
        assertTrue(FobRadio.enemyMayDig(false));
    }
}
