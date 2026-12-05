package com.pwp.core.metrics;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class MetricsTest {
    @Test
    void closedServerLeavesTheList() {
        long before = System.currentTimeMillis();
        Metrics.recordServer("match_77", 3, 12.0, 20.0, 900, 4000);
        assertTrue(Metrics.servers(before + 30_000).containsKey("match_77"));
        assertFalse(Metrics.servers(before + Metrics.SERVER_GONE_MS + 5_000).containsKey("match_77"));
        // забыт насовсем: ранний опрос после этого его не вернёт
        assertFalse(Metrics.servers(before).containsKey("match_77"));
    }
}
