package com.pwp.api.chat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

class ChatTextTest {
    @Test
    void stripsFormattingAndControl() {
        assertEquals("cAdmin: бан", ChatText.clean("\u00a7cAdmin: бан"));
        assertEquals("ab", ChatText.clean("a\nb"));
        assertNull(ChatText.clean("  \u00a7\n "));
        assertNull(ChatText.clean(null));
    }

    @Test
    void cutsToVanillaLength() {
        assertEquals(ChatText.MAX_LENGTH, ChatText.clean("x".repeat(40_000)).length());
    }
}
