package com.pigeostudios.pwp.warfare.build;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pigeostudios.pwp.warfare.build.MineBurial.Deny;
import com.pigeostudios.pwp.warfare.build.MineBurial.Kind;
import org.junit.jupiter.api.Test;

class MineBurialTest {
    @Test
    void onlyFlatMinesCanBeBuried() {
        assertEquals(Kind.TM_62, Kind.of("superbwarfare:tm_62"));
        assertEquals(Kind.BLU_43, Kind.of("superbwarfare:blu_43"));
        assertNull(Kind.of("superbwarfare:claymore"));
        assertNull(Kind.of("superbwarfare:c4"));
    }

    @Test
    void denyReasons() {
        assertNull(MineBurial.check(true, false, true, true));
        assertEquals(Deny.ENEMY, MineBurial.check(false, false, true, true));
        assertEquals(Deny.ALREADY, MineBurial.check(true, true, true, true));
        assertEquals(Deny.NOT_SETTLED, MineBurial.check(true, false, false, true));
        assertEquals(Deny.HARD_GROUND, MineBurial.check(true, false, true, false));
    }

    @Test
    void mineStaysSlightlyVisible() {
        for (Kind k : Kind.values()) {
            assertTrue(k.top() > 0, k + ": мина не должна исчезать целиком");
            assertTrue(k.top() <= 1F / 16F, k + ": над грунтом не выше пикселя");
        }
    }

    @Test
    void patchesAreStableAndLeaveTheCentreOpen() {
        for (Kind k : Kind.values()) {
            var patches = MineBurial.patches(k, 42L);
            assertEquals(patches, MineBurial.patches(k, 42L));
            for (var p : patches) {
                double dist = Math.hypot(p.x(), p.z());
                assertTrue(dist - p.half() > 0, k + ": клочок не закрывает середину");
                assertTrue(dist <= k.radius(), k + ": клочок лежит на мине");
            }
        }
    }
}
