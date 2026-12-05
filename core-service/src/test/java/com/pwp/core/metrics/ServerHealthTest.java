package com.pwp.core.metrics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ServerHealthTest {
    private static final long T0 = 1_000_000_000L;

    private static ServerHealth.Sample s(long at, double tps) {
        return new ServerHealth.Sample(at, 5, tps, tps > 0 ? 1000.0 / tps : 0, 1024, 4096, 30);
    }

    private static Map<String, Object> only(ServerHealth h, long now) {
        List<Map<String, Object>> list = h.snapshot(now);
        assertEquals(1, list.size());
        return list.get(0);
    }

    @Test
    void statusByLastTps() {
        assertEquals("ok", ServerHealth.status(s(0, 20), false));
        assertEquals("lag", ServerHealth.status(s(0, 16), false));
        assertEquals("bad", ServerHealth.status(s(0, 9), false));
        assertEquals("nodata", ServerHealth.status(s(0, 0), false)); // старый сервер без perf
        assertEquals("down", ServerHealth.status(s(0, 20), true));
    }

    @Test
    void stabilityDipsAndMinOverWindow() {
        ServerHealth h = new ServerHealth();
        double[] tps = {20, 20, 12, 14, 20, 20, 17, 20, 20, 20};
        for (int i = 0; i < tps.length; i++) h.record("lobby", s(T0 + i * 10_000L, tps[i]), 0);
        Map<String, Object> m = only(h, T0 + 95_000L);
        assertEquals("ok", m.get("status"));
        assertEquals(70, m.get("stability")); // 7 из 10 замеров с TPS ≥ 18
        assertEquals(2, m.get("dips")); // 12–14 и 17 — два захода ниже нормы
        assertEquals(12.0, m.get("minTps"));
        assertEquals(0, m.get("gaps"));
        assertEquals(20.0, m.get("tps"));
        assertEquals(30.0, m.get("cpu"));
    }

    @Test
    void silenceIsDownThenMatchIsForgotten() {
        ServerHealth h = new ServerHealth();
        h.record("match_match_01", s(T0, 20), 0);
        h.record("lobby", s(T0, 20), 0);
        List<Map<String, Object>> list = h.snapshot(T0 + ServerHealth.DOWN_MS + 1);
        assertEquals("lobby", list.get(0).get("name")); // лобби первым
        assertEquals("down", list.get(1).get("status"));
        assertFalse(list.get(1).containsKey("uptimeSec"));
        assertEquals(1, list.get(1).get("gaps"));
        // матч забыт через 3 минуты, лобби висит «без связи»
        List<Map<String, Object>> later = h.snapshot(T0 + ServerHealth.FORGET_MATCH_MS + 1);
        assertEquals(1, later.size());
        assertEquals("down", later.get(0).get("status"));
    }

    @Test
    void gapInsideWindowCountsAndRestartsRun() {
        ServerHealth h = new ServerHealth();
        h.record("lobby", s(T0, 20), 0);
        h.record("lobby", s(T0 + 5 * 60_000L, 20), 0); // 5 минут тишины — обрыв
        Map<String, Object> m = only(h, T0 + 5 * 60_000L + 30_000L);
        assertEquals(1, m.get("gaps"));
        assertEquals(30L, m.get("uptimeSec")); // аптайм — от возвращения, сервер свой не прислал
    }

    @Test
    void nextMatchWithTheSameNumberStartsFresh() {
        ServerHealth h = new ServerHealth();
        h.record("match_match_01", s(T0, 9), 1800);
        h.record("match_match_01", s(T0 + 2 * 60_000L, 20), 40); // новый процесс в той же папке
        Map<String, Object> m = only(h, T0 + 2 * 60_000L + 1_000L);
        assertEquals(0, m.get("gaps"));
        assertEquals(1, m.get("samples"));
        assertEquals(100, m.get("stability"));
    }

    @Test
    void lobbyRestartStaysVisibleAsGap() {
        ServerHealth h = new ServerHealth();
        h.record("lobby", s(T0, 20), 1800);
        h.record("lobby", s(T0 + 2 * 60_000L, 20), 40);
        assertEquals(1, only(h, T0 + 2 * 60_000L + 1_000L).get("gaps"));
    }

    @Test
    void reportedUptimeWins() {
        ServerHealth h = new ServerHealth();
        h.record("lobby", s(T0, 20), 3600);
        assertEquals(3605L, only(h, T0 + 5_000L).get("uptimeSec"));
    }

    @Test
    void oldSamplesLeaveWindow() {
        ServerHealth h = new ServerHealth();
        h.record("lobby", s(T0, 5), 0);
        h.record("lobby", s(T0 + ServerHealth.WINDOW_MS, 20), 0);
        Map<String, Object> m = only(h, T0 + ServerHealth.WINDOW_MS + 1_000L);
        assertEquals(100, m.get("stability"));
        assertEquals(1, m.get("samples"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void historyPerMinuteMinTpsMaxHeap() {
        long now = T0 + 10 * 60_000L;
        List<ServerHealth.Sample> samples = List.of(
                new ServerHealth.Sample(now - 10_000L, 1, 20, 10, 1000, 4000, -1),
                new ServerHealth.Sample(now - 20_000L, 1, 13, 70, 3000, 4000, 50),
                new ServerHealth.Sample(now - 5 * 60_000L, 1, 19, 20, 2000, 4000, 10));
        Map<String, Object> hist = ServerHealth.history(samples, now);
        List<Double> tps = (List<Double>) hist.get("tps");
        List<Double> heap = (List<Double>) hist.get("heap");
        List<Double> cpu = (List<Double>) hist.get("cpu");
        assertEquals(ServerHealth.MINUTES, tps.size());
        int last = ServerHealth.MINUTES - 1;
        assertEquals(13.0, tps.get(last)); // минимум минуты
        assertEquals(75.0, heap.get(last)); // максимум минуты
        assertEquals(50.0, cpu.get(last));
        assertEquals(19.0, tps.get(last - 5));
        assertNull(tps.get(last - 1)); // минута без замеров — пропуск
        assertTrue(tps.stream().filter(v -> v != null).count() == 2);
    }

    @Test
    void oldServerWithoutPerfHasNoStability() {
        ServerHealth h = new ServerHealth();
        h.record("lobby", s(T0, 0), 0);
        Map<String, Object> m = only(h, T0 + 1_000L);
        assertEquals("nodata", m.get("status"));
        assertNull(m.get("stability"));
        assertNull(m.get("tps"));
    }
}
