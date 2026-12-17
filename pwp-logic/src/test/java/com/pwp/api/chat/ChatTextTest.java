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
    void stripsInvisibleAndDirectionMarks() {
        // нулевой ширины, смена направления письма, изоляторы, BOM, разделители строк
        assertEquals("ab", ChatText.clean("a\u200b\u200c\u200d\u200e\u200fb"));
        assertEquals("abc", ChatText.clean("\u202ea\u202ab\u2066c\u2069\ufeff"));
        assertEquals("ab", ChatText.clean("a\u2028\u2029b"));
        // пустое на вид сообщение — пустое после очистки
        assertNull(ChatText.clean("\u2800\u2800 \u200b \u3164\uffa0"));
        assertNull(ChatText.clean("\u00a7\u200b"));
        // обычный текст и эмодзи-суррогаты не трогаем
        assertEquals("Привет \ud83d\ude00", ChatText.clean("Привет \ud83d\ude00"));
    }

    @Test
    void lineReplacesBreaksAndCuts() {
        assertEquals("a b", ChatText.line("a\nb", 10));
        assertEquals("a b", ChatText.line("a\u2028b", 10));
        assertEquals("cRed", ChatText.line("\u00a7cRed\u200b", 10));
        assertEquals("", ChatText.line(null, 10));
        assertEquals("", ChatText.line(" \u2800 ", 10));
        assertEquals("abc", ChatText.line("abcdef", 3));
        // суррогатная пара на границе не рвётся
        assertEquals("a", ChatText.line("a\ud83d\ude00", 2));
    }

    @Test
    void cutsToVanillaLength() {
        assertEquals(ChatText.MAX_LENGTH, ChatText.clean("x".repeat(40_000)).length());
    }
}
