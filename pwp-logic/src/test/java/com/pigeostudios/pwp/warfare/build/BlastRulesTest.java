package com.pigeostudios.pwp.warfare.build;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pigeostudios.pwp.warfare.build.BlastRules.Kind;
import com.pigeostudios.pwp.warfare.build.BlastRules.Survival;
import org.junit.jupiter.api.Test;

class BlastRulesTest {
    private static final Survival DEFAULTS = new Survival(0.7, 0.85, 0.8);

    @Test
    void structuresNeverFallRallyAlwaysFalls() {
        for (double roll : new double[] {0.0, 0.5, 0.999999}) {
            assertTrue(BlastRules.survivesExplosion(Kind.STRUCTURE, new Survival(0, 0, 0), roll));
            assertFalse(BlastRules.survivesExplosion(Kind.FRAGILE_STRUCTURE, new Survival(1, 1, 1), roll));
        }
    }

    @Test
    void worldSurvivesByShare() {
        assertTrue(BlastRules.survivesExplosion(Kind.SOFT, DEFAULTS, 0.69));
        assertFalse(BlastRules.survivesExplosion(Kind.SOFT, DEFAULTS, 0.7));
        assertTrue(BlastRules.survivesExplosion(Kind.HARD, DEFAULTS, 0.84));
        assertTrue(BlastRules.survivesExplosion(Kind.OTHER, DEFAULTS, 0.79));
        assertFalse(BlastRules.survivesExplosion(Kind.OTHER, DEFAULTS, 0.8));
    }

    @Test
    void shareOutsideRangeIsClamped() {
        Survival odd = new Survival(-1, 2, 0.5);
        assertEquals(0.0, odd.of(Kind.SOFT));
        assertEquals(1.0, odd.of(Kind.HARD));
        assertFalse(BlastRules.survivesExplosion(Kind.SOFT, odd, 0.0));
        assertTrue(BlastRules.survivesExplosion(Kind.HARD, odd, 0.999999));
    }

    @Test
    void directHitNeverBreaksStructures() {
        assertFalse(BlastRules.directHitBreaks(Kind.STRUCTURE, true));
        assertFalse(BlastRules.directHitBreaks(Kind.OTHER, false));
        assertTrue(BlastRules.directHitBreaks(Kind.OTHER, true));
        assertTrue(BlastRules.directHitBreaks(Kind.FRAGILE_STRUCTURE, true));
    }
}
