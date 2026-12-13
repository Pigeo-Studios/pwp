package com.pwp.api.moderation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ChatMuteTest {
    static final long NOW = 1_000_000_000L;

    @Test
    void termAndForever() {
        long until = ChatMute.until(30, NOW);
        assertTrue(ChatMute.active(until, NOW));
        assertFalse(ChatMute.active(until, NOW + 30 * 60_000L));
        assertEquals(30, ChatMute.minutesLeft(until, NOW));
        assertEquals(1, ChatMute.minutesLeft(until, until - 1));
        assertEquals(ChatMute.FOREVER, ChatMute.until(0, NOW));
        assertTrue(ChatMute.active(ChatMute.FOREVER, Long.MAX_VALUE));
        assertEquals(-1, ChatMute.minutesLeft(ChatMute.FOREVER, NOW));
    }

    @Test
    void noMuteOrBadTerm() {
        assertFalse(ChatMute.active(null, NOW));
        assertEquals(-1, ChatMute.until(-1, NOW));
        assertFalse(ChatMute.active(-1L, NOW));
    }
}
