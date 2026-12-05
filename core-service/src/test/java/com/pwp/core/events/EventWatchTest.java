package com.pwp.core.events;

import static org.junit.jupiter.api.Assertions.*;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class EventWatchTest {
    final AtomicLong now = new AtomicLong(10_000_000);
    final EventHub hub = new EventHub(10, 10, now::get);
    final AtomicReference<Map<String, Object>> seeding = new AtomicReference<>(seedingBody(14, "START", 6, 20, null));
    final AtomicReference<String> manifest = new AtomicReference<>("10:100:a:1");
    final EventWatch watch = new EventWatch(hub, seeding::get, manifest::get, now::get);
    final EventHubTest.FakeSink sink = new EventHubTest.FakeSink();

    static Map<String, Object> seedingBody(int online, String kind, int need, int target, String map) {
        Map<String, Object> m = new HashMap<>();
        m.put("available", true);
        m.put("online", online);
        m.put("lobby", online);
        Map<String, Object> goal = new HashMap<>();
        goal.put("kind", kind);
        goal.put("need", need);
        goal.put("target", target);
        m.put("goal", goal);
        if (map != null) {
            Map<String, Object> match = new LinkedHashMap<>();
            match.put("map", map);
            match.put("mode", "raas");
            match.put("phase", "BATTLE");
            match.put("players", 40);
            m.put("match", match);
        }
        return m;
    }

    void step(long ms) {
        now.addAndGet(ms);
        watch.tick();
    }

    @Test
    void firstTickOnlyRemembers() {
        hub.subscribe(sink, "1.1.1.1", null, null, null);
        watch.tick();
        assertTrue(sink.got.isEmpty());
    }

    @Test
    void goalChangeIsSentButNotMoreThanEvery30s() {
        watch.tick();
        hub.subscribe(sink, "1.1.1.1", null, null, null);
        seeding.set(seedingBody(15, "START", 5, 20, null));
        step(15_000); // рано: с базовой точки прошло 15 с
        assertTrue(sink.got.isEmpty());
        step(15_000);
        assertEquals(List.of("seeding"), sink.types());
        assertTrue(sink.got.get(0).contains("\"need\":5"));
        step(15_000); // ничего не изменилось
        assertEquals(1, sink.got.size());
    }

    @Test
    void onlineOnlyChangeWaitsAMinute() {
        watch.tick();
        hub.subscribe(sink, "1.1.1.1", null, null, null);
        seeding.set(seedingBody(30, "START", 6, 20, null)); // цель та же, онлайн другой
        step(30_000);
        assertTrue(sink.got.isEmpty());
        step(30_000);
        assertEquals(List.of("seeding"), sink.types());
    }

    @Test
    void matchStartAndEndAreSentWithoutScore() {
        watch.tick();
        hub.subscribe(sink, "1.1.1.1", null, null, null);
        seeding.set(seedingBody(14, "START", 6, 20, "takmachka"));
        step(15_000);
        assertEquals(List.of("match"), sink.types());
        String data = sink.got.get(0);
        assertTrue(data.contains("takmachka") && data.contains("raas"));
        assertFalse(data.contains("players"));
        seeding.set(seedingBody(14, "START", 6, 20, null));
        step(15_000);
        assertEquals(List.of("match", "match"), sink.types());
    }

    @Test
    void manifestChangeAnnouncesUpdateOnce() {
        watch.tick(); // запомнили подпись
        hub.subscribe(sink, "1.1.1.1", null, null, null);
        manifest.set("11:120:b:1");
        for (int i = 0; i < EventWatch.MANIFEST_EVERY; i++) step(15_000);
        assertEquals(List.of("update"), sink.types());
        for (int i = 0; i < EventWatch.MANIFEST_EVERY * 2; i++) step(15_000);
        assertEquals(1, sink.got.size());
    }

    @Test
    void dbDownSkipsManifest() {
        manifest.set(null);
        watch.tick();
        manifest.set("1:1:a:1");
        hub.subscribe(sink, "1.1.1.1", null, null, null);
        for (int i = 0; i < EventWatch.MANIFEST_EVERY; i++) step(15_000);
        assertTrue(sink.got.isEmpty()); // первая удачная сверка — только запоминает
    }

    @Test
    void snapshotHasNoTicketsOrPlayers() {
        Map<String, Object> s = EventWatch.snapshot(seedingBody(14, "START", 6, 20, "takmachka"));
        assertEquals(14, s.get("online"));
        assertEquals("START", s.get("kind"));
        assertTrue(s.toString().contains("takmachka"));
        assertFalse(s.toString().contains("players"));
        assertEquals(Map.of("available", false), EventWatch.snapshot(Map.of("available", false)));
    }

    @Test
    void shouldSendSeedingRules() {
        var a = new EventWatch.Seeding(14, 14, "START", 6, 20);
        var b = new EventWatch.Seeding(15, 15, "START", 5, 20);
        var c = new EventWatch.Seeding(16, 16, "START", 6, 20);
        assertFalse(EventWatch.shouldSendSeeding(a, a, 600_000));
        assertFalse(EventWatch.shouldSendSeeding(a, b, 10_000));
        assertTrue(EventWatch.shouldSendSeeding(a, b, 30_000));
        assertFalse(EventWatch.shouldSendSeeding(a, c, 45_000));
        assertTrue(EventWatch.shouldSendSeeding(a, c, 60_000));
        assertTrue(EventWatch.shouldSendSeeding(null, a, 30_000)); // лобби ожило
        assertTrue(EventWatch.shouldSendSeeding(a, null, 30_000)); // лобби замолчало
    }

    @Test
    void seasonStartAndEndAreEvents() {
        AtomicReference<String> season = new AtomicReference<>("");
        watch.withSeason(season::get);
        watch.tick(); // базовая точка
        hub.subscribe(sink, "1.1.1.1", null, null, null);
        step(15_000);
        assertTrue(sink.got.isEmpty());
        season.set("newyear");
        step(15_000);
        assertEquals(List.of("season"), sink.types());
        assertTrue(sink.got.get(0).endsWith("{\"id\":\"newyear\"}"), sink.got.get(0));
        step(15_000); // тот же сезон — тишина
        assertEquals(1, sink.got.size());
        season.set("");
        step(15_000);
        assertEquals(List.of("season", "season"), sink.types());
        assertTrue(sink.got.get(1).endsWith("{\"id\":\"\"}"), sink.got.get(1));
        season.set("newyear"); // праздник включили снова, первое начало ещё в кольце
        step(15_000);
        assertEquals(List.of("season", "season", "season"), sink.types());
        assertTrue(sink.got.get(2).endsWith("{\"id\":\"newyear\"}"), sink.got.get(2));
    }
}
