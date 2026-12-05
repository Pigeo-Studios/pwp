package com.pwp.api.lobby;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class MatchServerNameTest {
    @Test
    void folderNameIsNotPrefixedTwice() {
        assertEquals("match_05", MatchServerName.of("match_05"));
        assertEquals("match_server", MatchServerName.of("server"));
    }

    @Test
    void idFromHeartbeatName() {
        assertEquals(5, MatchServerName.id(MatchServerName.of("match_05")));
        assertEquals(12, MatchServerName.id("match_12"));
        assertEquals(-1, MatchServerName.id("lobby"));
        assertEquals(-1, MatchServerName.id("match_server"));
        assertEquals(-1, MatchServerName.id(null));
    }
}
