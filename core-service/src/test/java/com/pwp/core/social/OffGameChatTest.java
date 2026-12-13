package com.pwp.core.social;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Волна 3Б, I: строка с сайта/лаунчера/Discord — очистка, мут из базы, частота, фильтр слов. */
class OffGameChatTest {
    static final String A = "aaaaaaaa-0000-0000-0000-0000000000a1";
    final Set<String> muted = new HashSet<>();
    OffGameChat.Mutes old;

    @BeforeEach
    void setUp() {
        old = OffGameChat.mutes;
        OffGameChat.mutes = (uuid, now) -> muted.contains(uuid);
        OffGameChat.forget(A);
    }

    @AfterEach
    void tearDown() {
        OffGameChat.mutes = old;
    }

    @Test
    void cleansAndMasks() throws Exception {
        OffGameChat.Check c = OffGameChat.check(A, "  §cпривет\u0007  ", 1_000);
        assertTrue(c.ok());
        assertEquals("cпривет", c.text());
        String rude = com.pwp.api.chat.ChatFilter.DEFAULT_RULES.stream()
                .map(r -> r.replaceAll("[=^]", "").trim())
                .filter(r -> r.matches("[а-яё]{3,}"))
                .findFirst()
                .orElseThrow();
        OffGameChat.Check m = OffGameChat.check(A, "ты " + rude + "!", 2_000);
        assertTrue(m.ok());
        assertNotEquals("ты " + rude + "!", m.text());
        assertEquals("empty", OffGameChat.check(A, " § ", 3_000).deny());
    }

    @Test
    void muteFromDatabaseAndRateLimit() throws Exception {
        muted.add(A);
        assertEquals("muted", OffGameChat.check(A, "привет", 1_000).deny());
        muted.clear();
        assertTrue(OffGameChat.check(A, "раз", 10_000).ok());
        assertEquals("repeat", OffGameChat.check(A, "раз", 10_100).deny());
        assertTrue(OffGameChat.check(A, "два", 10_200).ok());
        assertTrue(OffGameChat.check(A, "три", 10_300).ok());
        assertTrue(OffGameChat.check(A, "четыре", 10_400).ok());
        assertFalse(OffGameChat.check(A, "пять", 10_500).ok());
    }
}
