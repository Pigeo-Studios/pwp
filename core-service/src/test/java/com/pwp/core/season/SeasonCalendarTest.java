package com.pwp.core.season;

import static org.junit.jupiter.api.Assertions.*;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Map;
import org.junit.jupiter.api.Test;

class SeasonCalendarTest {
    static final String TWO = """
            {"zone":"Europe/Moscow","seasons":[
              {"id":"newyear","from":"12-25","to":"01-14","title":{"ru":"С Новым годом","en":"Happy New Year"},
               "body":{"ru":"Тёплых привалов"},"accent":"#8FD6FF","particles":"snow","sound":"bells","event":{"title":"x"}},
              {"id":"halloween","from":"10-28","to":"11-02","title":{"en":"Halloween"},"particles":"leaves","sound":"spooky"}
            ]}""";

    @Test
    void newYearSpansTheTurnOfTheYear() {
        SeasonCalendar c = SeasonCalendar.parse(TWO);
        assertEquals("newyear", c.activeId(LocalDate.of(2026, 12, 25)));
        assertEquals("newyear", c.activeId(LocalDate.of(2026, 12, 31)));
        assertEquals("newyear", c.activeId(LocalDate.of(2027, 1, 1)));
        assertEquals("newyear", c.activeId(LocalDate.of(2027, 1, 14)));
        assertEquals("", c.activeId(LocalDate.of(2027, 1, 15)));
        assertEquals("", c.activeId(LocalDate.of(2026, 12, 24)));
        SeasonCalendar.Window w = c.active(LocalDate.of(2027, 1, 3));
        assertEquals(LocalDate.of(2026, 12, 25), w.start());
        assertEquals(LocalDate.of(2027, 1, 14), w.end());
    }

    @Test
    void nextIsTheNearestStart() {
        SeasonCalendar c = SeasonCalendar.parse(TWO);
        assertEquals("halloween", c.next(LocalDate.of(2026, 6, 1)).season().id);
        assertEquals(LocalDate.of(2026, 12, 25), c.next(LocalDate.of(2026, 12, 3)).start());
        // в Новый год следующий — Хеллоуин следующего года
        assertEquals(LocalDate.of(2027, 10, 28), c.next(LocalDate.of(2027, 1, 2)).start());
    }

    @Test
    void bodyCarriesThemeAndCleansValues() {
        Map<String, Object> b = SeasonCalendar.parse(TWO).body(LocalDate.of(2026, 12, 31));
        @SuppressWarnings("unchecked")
        Map<String, Object> a = (Map<String, Object>) b.get("active");
        assertEquals("newyear", a.get("id"));
        assertEquals("2026-12-25", a.get("start"));
        assertEquals("#8fd6ff", a.get("accent"));
        assertEquals("snow", a.get("particles"));
        assertEquals("bells", a.get("sound"));
        assertEquals("", a.get("background"));
        assertNotNull(a.get("event"));
        assertEquals("halloween", ((Map<?, ?>) b.get("next")).get("id"));
        assertTrue(SeasonCalendar.json(b).contains("\"next\":{\"id\":\"halloween\",\"start\":\"2027-10-28\"}"));
    }

    @Test
    void badEntriesAreSkippedNotFatal() {
        SeasonCalendar c = SeasonCalendar.parse("""
                {"seasons":[
                  {"id":"Bad Id","from":"12-25","to":"01-01","title":{"ru":"a"}},
                  {"id":"nodate","from":"25.12","to":"01-01","title":{"ru":"a"}},
                  {"id":"notitle","from":"12-25","to":"01-01","title":{"uk":"лише укр"}},
                  {"id":"ok","from":"02-01","to":"02-03","title":{"ru":"ок"},"accent":"red","particles":"fire",
                   "sound":"x","background":"javascript:alert(1)"},
                  {"id":"ok","from":"03-01","to":"03-02","title":{"ru":"повтор"}}
                ]}""");
        assertEquals(1, c.size());
        SeasonCalendar.Window w = c.active(LocalDate.of(2027, 2, 2));
        assertEquals("ok", w.season().id);
        assertEquals("", w.season().accent);
        assertEquals("none", w.season().particles);
        assertEquals("radio", w.season().sound);
        assertEquals("", w.season().background);
        assertEquals(0, SeasonCalendar.parse("{oops").size());
        assertEquals(0, SeasonCalendar.parse("").size());
    }

    @Test
    void backgroundAllowsWebAndCorePathsOnly() {
        assertEquals("https://cdn.example/x.webp", SeasonCalendar.safeUrl(" https://cdn.example/x.webp "));
        assertEquals("/season/newyear.webp", SeasonCalendar.safeUrl("/season/newyear.webp"));
        assertEquals("", SeasonCalendar.safeUrl("//evil.example/x"));
        assertEquals("", SeasonCalendar.safeUrl("file:///c:/x"));
        assertEquals("", SeasonCalendar.safeUrl("/a b"));
    }

    @Test
    void longTextsAreCut() {
        String longTitle = "Т".repeat(200);
        SeasonCalendar c = SeasonCalendar.parse("{\"seasons\":[{\"id\":\"a\",\"from\":\"01-01\",\"to\":\"01-02\",\"title\":{\"ru\":\"" + longTitle + "\"}}]}");
        String t = c.active(LocalDate.of(2027, 1, 1)).season().title.get("ru");
        assertEquals(SeasonCalendar.TITLE_MAX, t.length());
        assertTrue(t.endsWith("…"));
    }

    @Test
    void etagIsStableAndChangesWithBody() {
        SeasonCalendar c = SeasonCalendar.parse(TWO);
        String a = SeasonCalendar.json(c.body(LocalDate.of(2026, 12, 31)));
        String b = SeasonCalendar.json(c.body(LocalDate.of(2026, 12, 31)));
        String d = SeasonCalendar.json(c.body(LocalDate.of(2027, 2, 1)));
        assertEquals(SeasonCalendar.etag(a), SeasonCalendar.etag(b));
        assertNotEquals(SeasonCalendar.etag(a), SeasonCalendar.etag(d));
        assertTrue(SeasonCalendar.etag(a).matches("\"[0-9a-f]{16}\""));
    }

    @Test
    void bundledCalendarParsesFully() throws Exception {
        try (InputStream in = SeasonCalendar.class.getResourceAsStream("/seasons.json")) {
            assertNotNull(in);
            SeasonCalendar c = SeasonCalendar.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
            assertEquals(2, c.size());
            SeasonCalendar.Window w = c.active(LocalDate.of(2026, 12, 31));
            assertEquals("newyear", w.season().id);
            for (String lang : new String[] {"ru", "uk", "en"}) {
                assertTrue(w.season().title.containsKey(lang), lang);
                assertTrue(w.season().body.containsKey(lang), lang);
            }
        }
    }
}
