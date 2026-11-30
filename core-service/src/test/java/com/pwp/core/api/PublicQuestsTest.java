package com.pwp.core.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Публичные задания недели: одни на всех, без данных игроков. */
class PublicQuestsTest {
    private static final Set<String> KEYS = Set.of("id", "kind", "target", "rewardXp", "rewardCoins");

    @Test
    void weekQuestsArePublicAndComplete() {
        long now = 1_796_000_000_000L;
        Map<String, Object> m = PublicController.weekQuests(now);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> quests = (List<Map<String, Object>>) m.get("quests");
        assertFalse(quests.isEmpty());
        assertTrue((long) m.get("endsAt") > now, "неделя кончается в будущем");
        for (Map<String, Object> q : quests) {
            assertEquals(KEYS, q.keySet(), "только правила задания, без uuid и прогресса");
            assertTrue((int) q.get("target") > 0);
        }
        assertEquals(m, PublicController.weekQuests(now + 1000), "в пределах недели — одно и то же");
    }

}
