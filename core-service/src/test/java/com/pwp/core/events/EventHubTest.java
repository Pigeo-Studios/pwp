package com.pwp.core.events;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class EventHubTest {
    /** Клиент-заглушка: копит события, может «отвалиться». */
    static final class FakeSink implements EventHub.Sink {
        final List<String> got = new ArrayList<>();
        boolean alive = true;
        boolean closed;

        @Override
        public boolean send(String id, String type, String data) {
            if (!alive) return false;
            got.add((id == null ? "-" : id) + " " + type + " " + data);
            return true;
        }

        @Override
        public boolean ping() {
            return alive;
        }

        @Override
        public void close() {
            closed = true;
        }

        List<String> types() {
            return got.stream().map(s -> s.split(" ")[1]).toList();
        }
    }

    final AtomicLong now = new AtomicLong(1_000_000);
    final EventHub hub = new EventHub(2, 3, now::get);

    @Test
    void publicEventReachesEveryone_personalOnlyOwner() {
        FakeSink anon = new FakeSink();
        FakeSink alice = new FakeSink();
        FakeSink bob = new FakeSink();
        hub.subscribe(anon, "1.1.1.1", null, null, null);
        hub.subscribe(alice, "2.2.2.2", "alice", null, null);
        hub.subscribe(bob, "3.3.3.3", "bob", null, null);

        hub.publish("news", null, Map.of("id", 1, "title", "Привет"));
        hub.publishTo("alice", "reply", Map.of("ticket", 7));

        assertEquals(List.of("news"), anon.types());
        assertEquals(List.of("news", "reply"), alice.types());
        assertEquals(List.of("news"), bob.types());
    }

    @Test
    void lastEventIdReplaysMissedWithoutDuplicates() {
        EventHub.Event a = hub.publish("news", null, Map.of("id", 1));
        EventHub.Event b = hub.publish("news", null, Map.of("id", 2));
        hub.publishTo("bob", "reply", Map.of("ticket", 1)); // чужое личное не досылается
        EventHub.Event c = hub.publish("event", null, Map.of("id", 3));

        FakeSink s = new FakeSink();
        hub.subscribe(s, "1.1.1.1", "alice", Long.toString(a.id()), null);
        assertEquals(2, s.got.size());
        assertTrue(s.got.get(0).startsWith(b.id() + " news"));
        assertTrue(s.got.get(1).startsWith(c.id() + " event"));

        // без Last-Event-ID — только новое
        FakeSink fresh = new FakeSink();
        hub.subscribe(fresh, "2.2.2.2", null, null, null);
        assertTrue(fresh.got.isEmpty());
        // мусор в заголовке — как без него
        FakeSink junk = new FakeSink();
        hub.subscribe(junk, "3.3.3.3", null, "abc", null);
        assertTrue(junk.got.isEmpty());
    }

    @Test
    void staleSeedingIsNotReplayed() {
        EventHub.Event start = hub.publish("news", null, Map.of("id", 0));
        hub.publish("seeding", null, Map.of("need", 6));
        hub.publish("news", null, Map.of("id", 1));
        now.addAndGet(5 * 60_000); // 5 минут спустя «не хватает 6» уже неправда
        FakeSink s = new FakeSink();
        hub.subscribe(s, "1.1.1.1", null, Long.toString(start.id()), null);
        assertEquals(List.of("news"), s.types());
    }

    @Test
    void idsGrowAcrossRestarts() {
        long first = hub.publish("news", null, Map.of()).id();
        now.addAndGet(1000);
        EventHub restarted = new EventHub(2, 3, now::get);
        assertTrue(restarted.publish("news", null, Map.of()).id() > first);
    }

    @Test
    void sameKeyIsSentOnce() {
        FakeSink s = new FakeSink();
        hub.subscribe(s, "1.1.1.1", null, null, null);
        assertNotNull(hub.publish("news", "news:5", Map.of("id", 5)));
        assertNull(hub.publish("news", "news:5", Map.of("id", 5, "title", "правка")));
        assertEquals(1, s.got.size());
    }

    @Test
    void limitsPerIpAndTotal() {
        assertEquals(EventHub.Open.OK, hub.subscribe(new FakeSink(), "1.1.1.1", null, null, null));
        assertEquals(EventHub.Open.OK, hub.subscribe(new FakeSink(), "1.1.1.1", null, null, null));
        assertEquals(EventHub.Open.IP_LIMIT, hub.check("1.1.1.1"));
        assertEquals(EventHub.Open.IP_LIMIT, hub.subscribe(new FakeSink(), "1.1.1.1", null, null, null));
        assertEquals(EventHub.Open.OK, hub.subscribe(new FakeSink(), "2.2.2.2", null, null, null));
        assertEquals(EventHub.Open.FULL, hub.subscribe(new FakeSink(), "3.3.3.3", null, null, null));
        assertEquals(3, hub.size());
    }

    @Test
    void deadClientIsDroppedOnSendAndPing() {
        FakeSink dead = new FakeSink();
        FakeSink live = new FakeSink();
        hub.subscribe(dead, "1.1.1.1", null, null, null);
        hub.subscribe(live, "2.2.2.2", null, null, null);
        dead.alive = false;
        hub.publish("news", null, Map.of());
        assertTrue(dead.closed);
        assertEquals(1, hub.size());

        live.alive = false;
        hub.ping();
        assertEquals(0, hub.size());
    }

    @Test
    void snapshotGoesFirstWithoutId() {
        FakeSink s = new FakeSink();
        hub.subscribe(s, "1.1.1.1", null, null, Map.of("online", 87));
        assertEquals(List.of("- state {\"online\":87}"), s.got);
    }

    @Test
    void longTitleIsShortenedToFit() {
        String title = "Очень длинный заголовок новости ".repeat(20);
        EventHub.Event e = hub.publish("news", null, Map.of("id", 1, "title", title));
        assertTrue(e.data().getBytes(StandardCharsets.UTF_8).length <= EventHub.MAX_DATA_BYTES, e.data());
        assertTrue(e.data().contains("…"));
        assertTrue(e.data().contains("\"id\":1"));
    }

    @Test
    void ringKeepsLastEvents() {
        for (int i = 0; i < EventHub.RING + 10; i++) hub.publish("news", null, Map.of("i", i));
        assertEquals(EventHub.RING, hub.ringCopy().size());
    }
}
