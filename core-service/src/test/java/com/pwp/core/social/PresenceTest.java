package com.pwp.core.social;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class PresenceTest {
    static final String A = "aaaaaaaa-0000-0000-0000-000000000001";

    @BeforeEach
    void reset() {
        Presence.clear();
    }

    @Test
    void lobbyThenMatchThenGone() {
        long t = System.currentTimeMillis();
        Presence.heartbeat("lobby", "", "", List.of(A), List.of("Alpha"), t);
        assertTrue(Presence.of(A, t).lobby());
        Presence.heartbeat("match_1", "takmachka", "aas", List.of(A), List.of("Alpha"), t + 1000);
        Presence.Where w = Presence.of(A, t + 1000);
        assertFalse(w.lobby());
        assertEquals("takmachka", w.map());
        // лобби больше его не видит — запись матча остаётся
        Presence.heartbeat("lobby", "", "", List.of(), List.of(), t + 2000);
        assertEquals("match_1", Presence.of(A, t + 2000).server());
        // матч его потерял — не в сети
        Presence.heartbeat("match_1", "takmachka", "aas", List.of(), List.of(), t + 3000);
        assertNull(Presence.of(A, t + 3000));
    }

    @Test
    void staleIsOffline() {
        long t = System.currentTimeMillis();
        Presence.heartbeat("lobby", "", "", List.of(A), null, t);
        assertNull(Presence.of(A, t + Presence.STALE_MS + 1));
        assertTrue(Presence.online(List.of(A), t).contains(A));
    }

    @Test
    void oldRecordsAreForgottenOnHeartbeat() {
        String b = "bbbbbbbb-0000-0000-0000-000000000002";
        long t = System.currentTimeMillis();
        Presence.heartbeat("match_7", "map", "aas", List.of(A), List.of("Alpha"), t);
        assertEquals(1, Presence.seenCount());
        // сервер матча закрылся, через сутки с лишним другой сервер шлёт heartbeat — старое забыто
        long later = t + Presence.FORGET_MS + Presence.SWEEP_EVERY_MS + 1;
        Presence.heartbeat("lobby", "", "", List.of(b), List.of("Beta"), later);
        assertEquals(1, Presence.seenCount());
        assertNull(Presence.of(A, later));
        assertNotNull(Presence.of(b, later));
        // вернулся — снова «в сети» в лобби
        Presence.heartbeat("lobby", "", "", List.of(A, b), List.of("Alpha", "Beta"), later + 1000);
        assertTrue(Presence.of(A, later + 1000).lobby());
    }

    @Test
    void sweepNotMoreOftenThanInterval() {
        long t = System.currentTimeMillis();
        long s = t + Presence.FORGET_MS + 1;
        Presence.heartbeat("x", "", "", List.of(), null, s); // первая чистка — сразу (пусто)
        Presence.heartbeat("lobby", "", "", List.of(A), null, t); // запись старше суток относительно s
        // с прошлой чистки прошло меньше интервала — не чистим, запись пока живёт
        Presence.heartbeat("y", "", "", List.of(), null, s + 1);
        assertEquals(1, Presence.seenCount());
        // интервал прошёл — забыта
        Presence.heartbeat("y", "", "", List.of(), null, s + Presence.SWEEP_EVERY_MS);
        assertEquals(0, Presence.seenCount());
    }

    @Test
    void eventsRing() {
        long before = SocialEvents.last();
        SocialEvents.direct("request", A, "Alpha", "b", 1);
        List<SocialEvents.Event> e = SocialEvents.after(before, 10);
        assertEquals(1, e.size());
        assertEquals("request", e.get(0).kind());
    }
}
