package com.pwp.api.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pwp.api.security.TelegramShare.Account;
import java.util.List;
import org.junit.jupiter.api.Test;

class TelegramShareTest {

    @Test
    void freeTelegramLinksToAnyone() {
        assertTrue(TelegramShare.canLink(List.of(), "user"));
        assertTrue(TelegramShare.canLink(null, "user"));
    }

    @Test
    void playersStayOneToOne() {
        assertFalse(TelegramShare.canLink(List.of(new Account("a", "user")), "user"));
        // модератор и помощник — тоже 1 к 1: исключение только у тех, кто раздаёт роли и правит базу
        assertFalse(TelegramShare.canLink(List.of(new Account("a", "moderator")), "helper"));
    }

    @Test
    void ownerOrAdminMayShare() {
        // альт владельца привязывается к Telegram владельца
        assertTrue(TelegramShare.canLink(List.of(new Account("a", "owner")), "user"));
        // и владелец — к Telegram, где уже его альт
        assertTrue(TelegramShare.canLink(List.of(new Account("a", "user")), "owner"));
        assertTrue(TelegramShare.canLink(List.of(new Account("a", "admin")), "user"));
    }

    @Test
    void pickPrefersWantedThenHighestRoleThenFirst() {
        List<Account> accs = List.of(new Account("alt", "user"), new Account("main", "owner"));
        assertEquals("main", TelegramShare.pick(accs, null).uuid());
        assertEquals("alt", TelegramShare.pick(accs, "alt").uuid());
        // чужой uuid — не выбор, берётся главный
        assertEquals("main", TelegramShare.pick(accs, "stranger").uuid());
        assertEquals(
                "a",
                TelegramShare.pick(List.of(new Account("a", "user"), new Account("b", "user")), "")
                        .uuid());
        assertNull(TelegramShare.pick(List.of(), "a"));
    }
}
