package com.pwp.api.cosmetics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pwp.api.cosmetics.FounderFx.WingPose;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Визуалы основателя: кто носит, перелив ника, поза крыльев. */
class FounderFxTest {

    @Test
    void onlyOwnerInCreativeAndNeverBot() {
        assertTrue(FounderFx.active(true, true, false));
        assertFalse(FounderFx.active(true, false, false), "вышел из креатива — играет как все");
        assertFalse(FounderFx.active(false, true, false), "админ в креативе — не основатель");
        assertFalse(FounderFx.active(true, true, true));
    }

    @Test
    void shimmerStaysInFirePalette() {
        for (long t = 0; t < 5000; t += 37) {
            for (int i = 0; i < 20; i++) {
                int c = FounderFx.shimmer(i, t);
                int r = (c >> 16) & 255, g = (c >> 8) & 255, b = c & 255;
                assertTrue(r >= g && r > b, "красный главный: " + Integer.toHexString(c));
                assertTrue(r >= 0x6E, "не темнее тлеющего угля: " + Integer.toHexString(c));
            }
        }
    }

    @Test
    void shimmerFlareRunsAlongName() {
        // блик — самый яркий символ; он сдвигается со временем
        Set<Integer> brightest = new HashSet<>();
        for (long t = 0; t < 22 * 65; t += 65) {
            int best = -1, bestG = -1;
            for (int i = 0; i < 22; i++) {
                int g = (FounderFx.shimmer(i, t) >> 8) & 255;
                if (g > bestG) {
                    bestG = g;
                    best = i;
                }
            }
            brightest.add(best);
        }
        assertTrue(brightest.size() > 10, "блик пробегает по нику: " + brightest);
        assertNotEquals(FounderFx.shimmer(3, 0), FounderFx.shimmer(3, 400));
    }

    @Test
    void wingsSpreadInAirAndFoldOnGround() {
        WingPose ground = FounderFx.target(0F, false, 0F, 0F);
        WingPose air = FounderFx.target(1F, false, 0F, 0F);
        assertTrue(air.zRot() < ground.zRot(), "в воздухе раскрыты шире");
        assertTrue(air.joint() > ground.joint(), "сустав разогнут");
        WingPose crouch = FounderFx.target(0F, true, 0F, 0F);
        assertTrue(crouch.xRot() > ground.xRot(), "присел — прижаты к спине");
        assertEquals(0F, crouch.y(), 1e-6);
    }

    @Test
    void flapsFasterAndWiderWhenFlyingForward() {
        assertTrue(FounderFx.flapFreq(1F, 1F) > FounderFx.flapFreq(1F, 0F));
        assertTrue(FounderFx.flapFreq(1F, 0F) > FounderFx.flapFreq(0F, 0F));
        float swingGround = swing(0F, 0F);
        float swingHover = swing(1F, 0F);
        float swingFly = swing(1F, 1F);
        assertTrue(swingHover > swingGround * 3, "в воздухе машет, на земле дышит");
        assertTrue(swingFly > swingHover);
        // значения вне 0..1 не ломают позу
        WingPose wild = FounderFx.target(7F, false, -3F, 1F);
        assertEquals(FounderFx.target(1F, false, 0F, 1F), wild);
    }

    @Test
    void approachConvergesWithoutOvershoot() {
        float v = 0F;
        for (int i = 0; i < 200; i++) {
            float next = FounderFx.approach(v, 1F, 0.1F);
            assertTrue(next >= v && next <= 1F);
            v = next;
        }
        assertEquals(1F, v, 1e-3);
        assertEquals(1F, FounderFx.approach(0F, 1F, 5F), 1e-6);
    }

    private static float swing(float air, float moving) {
        float up = FounderFx.target(air, false, moving, (float) (Math.PI / 2)).xRot();
        float down =
                FounderFx.target(air, false, moving, (float) (-Math.PI / 2)).xRot();
        return up - down;
    }
}
