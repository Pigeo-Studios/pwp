package com.pwp.core.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.javalin.http.BadRequestResponse;
import org.junit.jupiter.api.Test;

class NewsControllerTest {
    private static JsonObject j(String s) {
        return JsonParser.parseString(s).getAsJsonObject();
    }

    @Test
    void validNewsWithDefaults() {
        var n = NewsController.parse(j("{\"title\":\" Патч 2.1 \",\"body\":\"Радиалка Y\"}"));
        assertEquals("Патч 2.1", n.title());
        assertEquals("news", n.tag());
        assertTrue(n.published());
        assertFalse(n.pinned());
        assertEquals("", n.imageUrl());
        assertTrue(n.notifyTg(), "рассылка ботами по умолчанию включена");
        assertTrue(n.notifyDiscord());
    }

    @Test
    void notifyFlagsCanBeTurnedOff() {
        var n = NewsController.parse(j("{\"title\":\"t\",\"body\":\"b\",\"notifyTg\":false,\"notifyDiscord\":false}"));
        assertFalse(n.notifyTg());
        assertFalse(n.notifyDiscord());
    }

    @Test
    void hiddenPinnedUpdate() {
        var n = NewsController.parse(j(
                "{\"title\":\"t\",\"body\":\"b\",\"tag\":\"UPDATE\",\"pinned\":true,\"published\":false,"
                        + "\"imageUrl\":\"https://pwp.example/i.png\"}"));
        assertEquals("update", n.tag());
        assertTrue(n.pinned());
        assertFalse(n.published());
    }

    @Test
    void rejectsBadInput() {
        assertThrows(BadRequestResponse.class, () -> NewsController.parse(j("{\"title\":\"\",\"body\":\"b\"}")));
        assertThrows(BadRequestResponse.class, () -> NewsController.parse(j("{\"title\":\"t\",\"body\":\"\"}")));
        assertThrows(
                BadRequestResponse.class,
                () -> NewsController.parse(j("{\"title\":\"t\",\"body\":\"b\",\"tag\":\"spam\"}")));
        assertThrows(
                BadRequestResponse.class,
                () -> NewsController.parse(j("{\"title\":\"t\",\"body\":\"b\",\"imageUrl\":\"javascript:alert(1)\"}")));
        assertThrows(
                BadRequestResponse.class,
                () -> NewsController.parse(j("{\"title\":\"" + "x".repeat(121) + "\",\"body\":\"b\"}")));
    }

    @Test
    void publishAtOptionalAndBounded() {
        long now = System.currentTimeMillis();
        assertEquals(null, NewsController.parse(j("{\"title\":\"t\",\"body\":\"b\"}")).publishAt(), "по умолчанию — сразу");
        assertEquals(null, NewsController.parse(j("{\"title\":\"t\",\"body\":\"b\",\"publishAt\":0}")).publishAt());
        long at = now + 3_600_000L;
        assertEquals(at, NewsController.parse(j("{\"title\":\"t\",\"body\":\"b\",\"publishAt\":" + at + "}")).publishAt());
        assertThrows(BadRequestResponse.class,
                () -> NewsController.parse(j("{\"title\":\"t\",\"body\":\"b\",\"publishAt\":-5}")));
        assertThrows(BadRequestResponse.class,
                () -> NewsController.parse(j("{\"title\":\"t\",\"body\":\"b\",\"publishAt\":\"завтра\"}")));
        long tooFar = now + 91L * 86_400_000L;
        assertThrows(BadRequestResponse.class,
                () -> NewsController.parse(j("{\"title\":\"t\",\"body\":\"b\",\"publishAt\":" + tooFar + "}")));
    }

    @Test
    void showAtFutureOrNow() {
        assertEquals(500L, com.pwp.core.db.NewsRepository.showAt(500L, 100L));
        assertEquals(100L, com.pwp.core.db.NewsRepository.showAt(50L, 100L), "прошлое — сейчас");
        assertEquals(100L, com.pwp.core.db.NewsRepository.showAt(null, 100L));
    }

    @Test
    void eventStartIsKeptOnlyForEvents() {
        long at = 1_798_000_000_000L; // декабрь 2026
        assertEquals(at, NewsController.parse(j("{\"title\":\"t\",\"body\":\"b\",\"tag\":\"event\",\"startsAt\":" + at + "}")).startsAt());
        assertEquals(0, NewsController.parse(j("{\"title\":\"t\",\"body\":\"b\",\"tag\":\"news\",\"startsAt\":" + at + "}")).startsAt(),
                "у обычной новости начала нет");
        assertEquals(0, NewsController.parse(j("{\"title\":\"t\",\"body\":\"b\",\"tag\":\"event\",\"startsAt\":null}")).startsAt());
        assertEquals(com.pwp.core.db.NewsRepository.KEEP, NewsController.parse(j("{\"title\":\"t\",\"body\":\"b\",\"tag\":\"event\"}")).startsAt(),
                "старая форма без поля — при правке не трогаем");
    }

    @Test
    void eventStartRejectsSecondsAndGarbage() {
        assertThrows(BadRequestResponse.class, () -> NewsController.parse(j("{\"title\":\"t\",\"body\":\"b\",\"tag\":\"event\",\"startsAt\":1798000000}")));
        assertThrows(BadRequestResponse.class, () -> NewsController.parse(j("{\"title\":\"t\",\"body\":\"b\",\"tag\":\"event\",\"startsAt\":\"завтра\"}")));
        assertThrows(BadRequestResponse.class, () -> NewsController.parse(j("{\"title\":\"t\",\"body\":\"b\",\"tag\":\"event\",\"startsAt\":9999999999999999}")));
    }
}
