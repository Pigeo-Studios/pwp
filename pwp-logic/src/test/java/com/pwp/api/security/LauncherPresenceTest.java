package com.pwp.api.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pwp.api.security.LauncherPresence.State;
import org.junit.jupiter.api.Test;

class LauncherPresenceTest {
    @Test
    void stateFromLatestSession() {
        assertEquals(State.NONE, LauncherPresence.of(false, false, "", 0, -1));
        assertEquals(State.LIVE, LauncherPresence.of(true, false, "", 60_000, 20_000));
        assertEquals(State.LIVE, LauncherPresence.of(true, false, "", 60_000, LauncherPresence.FRESH_MS));
        assertEquals(State.SILENT, LauncherPresence.of(true, false, "", 600_000, LauncherPresence.FRESH_MS + 1));
        // игра ещё грузится: heartbeat не было, но сессия свежая
        assertEquals(State.LIVE, LauncherPresence.of(true, false, "", 60_000, -1));
        assertEquals(State.SILENT, LauncherPresence.of(true, false, "", LauncherPresence.START_GRACE_MS, -1));
        assertEquals(State.REVOKED, LauncherPresence.of(true, true, "", 0, 0));
        assertEquals(State.FILES, LauncherPresence.of(true, true, LauncherPresence.REVOKE_FILES, 0, 0));
    }

    @Test
    void justJoinedIsNotKickedAndSwitchOffKicksNobody() {
        assertFalse(LauncherPresence.shouldKick(true, State.NONE, LauncherPresence.JOIN_GRACE_MS - 1));
        assertTrue(LauncherPresence.shouldKick(true, State.NONE, LauncherPresence.JOIN_GRACE_MS));
        assertTrue(LauncherPresence.shouldKick(true, State.FILES, 600_000));
        assertFalse(LauncherPresence.shouldKick(true, State.LIVE, 600_000));
        assertFalse(LauncherPresence.shouldKick(false, State.NONE, 600_000));
        assertFalse(LauncherPresence.shouldKick(true, null, 600_000));
        assertEquals(State.SILENT, State.parse("silent"));
        assertNull(State.parse("later"));
    }
}
