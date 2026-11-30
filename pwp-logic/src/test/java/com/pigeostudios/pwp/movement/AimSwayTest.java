package com.pigeostudios.pwp.movement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class AimSwayTest {
    @Test
    void noSourcesNoOffset() {
        float[] o = AimSway.offset(123.4, 0F, 0F, 0F);
        assertEquals(0F, o[0], 1e-9F);
        assertEquals(0F, o[1], 1e-9F);
    }

    @Test
    void woundThresholds() {
        assertEquals(0F, AimSway.woundAmp(20F));
        assertEquals(0F, AimSway.woundAmp(10.5F));
        assertEquals(AimSway.WOUND_SWAY_DEG, AimSway.woundAmp(10F));
        assertEquals(AimSway.BADLY_WOUNDED_SWAY_DEG, AimSway.woundAmp(6F));
        assertEquals(0F, AimSway.woundAmp(0F));
    }

    /** Пуля летит по повороту, который сервер знает с опозданием до тика: за тик взгляд не уходит далеко. */
    @Test
    void rateIsBoundedForServerAim() {
        assertTrue(AimSway.maxRateDegPerTick() < 0.6, "скорость " + AimSway.maxRateDegPerTick());
        float s = Stamina.MAX_SWAY_DEG, p = Suppression.MAX_SWAY_DEG, w = AimSway.BADLY_WOUNDED_SWAY_DEG;
        float[] prev = AimSway.offset(0, s, p, w);
        for (int i = 1; i <= 2000; i++) {
            double t = i / 10.0; // 10 кадров на тик
            float[] o = AimSway.offset(t, s, p, w);
            double d = Math.max(Math.abs(o[0] - prev[0]), Math.abs(o[1] - prev[1]));
            assertTrue(d <= AimSway.maxRateDegPerTick() / 10.0 + 1e-6, "скачок " + d + " на t=" + t);
            prev = o;
        }
    }

    @Test
    void offsetStaysWithinAmplitudes() {
        float s = Stamina.MAX_SWAY_DEG, p = Suppression.MAX_SWAY_DEG, w = AimSway.BADLY_WOUNDED_SWAY_DEG;
        for (int i = 0; i < 5000; i++) {
            float[] o = AimSway.offset(i * 0.37, s, p, w);
            assertTrue(Math.abs(o[0]) <= s * 0.8 + p * 0.6 + w + 1e-4);
            assertTrue(Math.abs(o[1]) <= s * 0.5 + p * 0.4 + w * 0.6 + 1e-4);
        }
    }
}
