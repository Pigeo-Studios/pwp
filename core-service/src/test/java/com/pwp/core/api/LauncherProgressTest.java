package com.pwp.core.api;

import static org.junit.jupiter.api.Assertions.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class LauncherProgressTest {
    @Test
    void xpTotalCountsAcrossLevels() {
        assertEquals(0, LauncherProgress.xpTotal(1, 0));
        assertEquals(500, LauncherProgress.xpTotal(1, 500));
        assertEquals(1000 + 250, LauncherProgress.xpTotal(2, 250)); // 1-й уровень стоит 1000
        assertEquals(1000 + 2000 + 10, LauncherProgress.xpTotal(3, 10));
        // повышение уровня: до — 2/1900, после — 3/100 → +200 XP
        assertEquals(200, LauncherProgress.xpTotal(3, 100) - LauncherProgress.xpTotal(2, 1900));
    }

    @Test
    void rolesSortedAndCapped() {
        Map<String, Long> rt = new LinkedHashMap<>();
        rt.put("rifleman", 600L);
        rt.put("medic", 36_000L);
        for (int i = 0; i < 6; i++) rt.put("r" + i, 60L * i);
        Map<String, Object> m = LauncherProgress.build(4, 0, 10, List.of(), null, rt);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> roles = (List<Map<String, Object>>) m.get("roles");
        assertEquals(LauncherProgress.MAX_ROLES, roles.size());
        assertEquals("medic", roles.get(0).get("role"));
        assertTrue((int) roles.get(0).get("level") > 1);
        assertEquals(4000L, m.get("xpNext"));
        assertNull(m.get("lastMatch"));
        assertFalse(m.containsKey("uuid"));
    }

    @Test
    void emptyPlayer() {
        Map<String, Object> m = LauncherProgress.build(0, 0, -5, null, null, null);
        assertEquals(1, m.get("level"));
        assertEquals(0L, m.get("xp"));
        assertEquals(List.of(), m.get("quests"));
        assertEquals(List.of(), m.get("roles"));
    }
}
