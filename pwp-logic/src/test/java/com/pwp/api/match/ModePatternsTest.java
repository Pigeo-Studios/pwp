package com.pwp.api.match;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.api.Test;

class ModePatternsTest {
    private static final Map<String, String> RESERVED = Map.of("micro", "micro", "warmup", "warmup");

    @Test
    void modeGetsItsOwnPattern() {
        List<String> names = List.of("full", "micro", "warmup");
        assertEquals(1, ModePatterns.choose("MICRO", names, RESERVED, new Random(1)));
        assertEquals(2, ModePatterns.choose("warmup", names, RESERVED, new Random(1)));
    }

    @Test
    void otherModesNeverGetReservedPatterns() {
        List<String> names = List.of("micro", "a", "warmup", "b");
        for (int seed = 0; seed < 50; seed++) {
            int i = ModePatterns.choose("aas", names, RESERVED, new Random(seed));
            assertTrue(i == 1 || i == 3, "seed " + seed + " → " + i);
        }
    }

    @Test
    void onlyReservedPatternsMeanCapturePoints() {
        // у takmachka паттерны только у «Плацдарм» и «Разминки»: AAS берёт обычные capturePoints
        assertEquals(-1, ModePatterns.choose("aas", List.of("micro", "warmup"), RESERVED, new Random(0)));
        assertEquals(-1, ModePatterns.choose("aas", List.of(), RESERVED, new Random(0)));
        assertEquals(-1, ModePatterns.choose("aas", null, RESERVED, new Random(0)));
    }

    @Test
    void missingOwnPatternFallsBackToFree() {
        assertEquals(0, ModePatterns.choose("micro", Arrays.asList("x", "warmup"), RESERVED, new Random(0)));
        assertNull(ModePatterns.ownPattern("aas", RESERVED));
        assertEquals("micro", ModePatterns.ownPattern(" Micro ", RESERVED));
    }
}
