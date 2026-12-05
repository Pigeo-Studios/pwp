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
    void eventsRing() {
        long before = SocialEvents.last();
        SocialEvents.direct("request", A, "Alpha", "b", 1);
        List<SocialEvents.Event> e = SocialEvents.after(before, 10);
        assertEquals(1, e.size());
        assertEquals("request", e.get(0).kind());
    }
}
