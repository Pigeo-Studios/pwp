package com.pwp.core.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import org.junit.jupiter.api.Test;

class SeedingViewTest {
    @SuppressWarnings("unchecked")
    private static Map<String, Object> sub(Map<String, Object> m, String key) {
        return (Map<String, Object>) m.get(key);
    }

    @Test
    void halfwayToMicroCountsWholeNetwork() {
        // 1 в лобби + 2 на разминке = 3 из 6 до «Микро»: пора звать
        Map<String, Object> m = SeedingView.build(true, 1, 2, 2, 20, 6, null);
        assertEquals(3, m.get("online"));
        assertEquals("MICRO", sub(m, "goal").get("kind"));
        assertEquals(3, sub(m, "goal").get("need"));
        assertEquals(6, sub(m, "battle").get("target"));
        assertEquals(3, sub(m, "battle").get("half"));
        assertEquals(true, sub(m, "battle").get("halfway"));
        assertEquals(6, sub(m, "thresholds").get("micro"));
        assertEquals(20, sub(m, "thresholds").get("full"));
    }

    @Test
    void battleReachedIsNotHalfway() {
        Map<String, Object> m = SeedingView.build(true, 0, 8, 2, 20, 6, Map.of("mode", "micro"));
        assertEquals("FULL", sub(m, "goal").get("kind"));
        assertEquals(12, sub(m, "goal").get("need"));
        assertFalse((Boolean) sub(m, "battle").get("halfway"));
    }

    @Test
    void lobbySilentMeansUnknown() {
        Map<String, Object> m = SeedingView.build(false, 0, 4, 0, 0, 0, null);
        assertFalse((Boolean) m.get("available"));
        assertEquals(4, m.get("online"));
        assertNull(m.get("goal"));
        assertNull(m.get("battle"));
    }

    @Test
    void noSeedingUsesStartThreshold() {
        Map<String, Object> m = SeedingView.build(true, 1, 0, 4, 0, 6, null);
        assertEquals("START", sub(m, "goal").get("kind"));
        assertEquals(0, sub(m, "thresholds").get("micro"));
        assertEquals(4, sub(m, "battle").get("target"));
        assertFalse((Boolean) sub(m, "battle").get("halfway"));
        assertTrue((Boolean) sub(SeedingView.build(true, 2, 0, 4, 0, 6, null), "battle").get("halfway"));
    }
}
