package com.pwp.core.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.pwp.api.progress.WeeklyQuests;
import com.pwp.core.model.MatchPlayer;
import com.pwp.core.model.MatchResult;
import com.pwp.core.progress.QuestService;
import io.javalin.http.BadRequestResponse;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Разбор и расчёт этапов 6–7 без БД: «Баг или идея», события воронки, воронка, D1/D7, строка задания. */
class ProgressControllerTest {
    static final String ME = "0f8fad5b-d9cb-469f-a165-70867728950e";

    private static JsonObject j(String s) {
        return JsonParser.parseString(s).getAsJsonObject();
    }

    @Test
    void feedbackParsedAndClipped() {
        var f = ProgressController.parseFeedback(j("{\"kind\":\"BUG\",\"uuid\":\"" + ME + "\",\"name\":\"Steve\","
                + "\"server\":\"match_01\",\"map\":\"takmachka\",\"mode\":\"micro\",\"pos\":\"10 64 -20\","
                + "\"versions\":\"pwpcore 1.0\",\"text\":\"Карта\\nне открывается\",\"log\":\"line\"}"));
        assertEquals("bug", f.kind);
        assertEquals("Карта\nне открывается", f.text, "перенос строки в тексте сохраняется");
        assertEquals("line", f.log);
        var big = ProgressController.parseFeedback(j("{\"kind\":\"idea\",\"uuid\":\"" + ME
                + "\",\"name\":\"Steve\",\"text\":\"" + "x".repeat(ProgressController.MAX_TEXT + 300) + "\",\"log\":\"" + "y".repeat(50_000) + "\"}"));
        assertEquals(ProgressController.MAX_TEXT, big.text.length());
        assertEquals(ProgressController.MAX_LOG, big.log.length());
    }

    @Test
    void feedbackContactIsCheckedAndOptional() {
        String head = "{\"kind\":\"bug\",\"uuid\":\"" + ME + "\",\"name\":\"Steve\",\"text\":\"сломалось\"";
        assertEquals("tg:pigeo_dev",
                ProgressController.parseFeedback(j(head + ",\"contact\":\"tg:pigeo_dev\"}")).contact);
        assertEquals("", ProgressController.parseFeedback(j(head + "}")).contact);
        assertThrows(BadRequestResponse.class,
                () -> ProgressController.parseFeedback(j(head + ",\"contact\":\"javascript:x\"}")));
    }

    @Test
    void feedbackAnswerNeedsStatusOrReply() {
        var a = ProgressController.parseAnswer(j("{\"by\":\"web\",\"status\":\"work\"}"));
        assertEquals(com.pwp.api.feedback.FeedbackStatus.WORK, a.status());
        assertEquals("", a.reply());
        assertEquals("admin", ProgressController.parseAnswer(j("{\"reply\":\"смотрим\"}")).by());
        assertThrows(BadRequestResponse.class, () -> ProgressController.parseAnswer(j("{}")));
        assertThrows(BadRequestResponse.class, () -> ProgressController.parseAnswer(j("{\"status\":\"open\"}")));
        assertThrows(BadRequestResponse.class, () -> ProgressController.parseAnswer(j("{\"status\":\"x\"}")));
    }

    @Test
    void feedbackRateLimitCarriesWait() {
        var r = ProgressController.rateLimited(new com.pwp.api.feedback.FeedbackLimits.Wait(90, true));
        assertEquals(false, r.success);
        assertEquals("rate_limited", r.error);
        assertEquals(java.util.Map.of("seconds", 90L, "daily", true), r.data);
    }

    @Test
    void feedbackRejectsBadInput() {
        assertThrows(BadRequestResponse.class, () -> ProgressController.parseFeedback(
                j("{\"kind\":\"spam\",\"uuid\":\"" + ME + "\",\"name\":\"Steve\",\"text\":\"длинный текст\"}")));
        assertThrows(BadRequestResponse.class, () -> ProgressController.parseFeedback(
                j("{\"kind\":\"bug\",\"uuid\":\"nope\",\"name\":\"Steve\",\"text\":\"длинный текст\"}")));
        assertThrows(BadRequestResponse.class, () -> ProgressController.parseFeedback(
                j("{\"kind\":\"bug\",\"uuid\":\"" + ME + "\",\"name\":\"<b>\",\"text\":\"длинный текст\"}")));
        assertThrows(BadRequestResponse.class, () -> ProgressController.parseFeedback(
                j("{\"kind\":\"bug\",\"uuid\":\"" + ME + "\",\"name\":\"Steve\",\"text\":\" \"}")));
    }

    @Test
    void eventsValidatedAndTimeClamped() {
        long now = 1_000_000_000_000L;
        var ev = ProgressController.parseEvents(
                j("{\"server\":\"lobby\",\"events\":[{\"uuid\":\"" + ME + "\",\"step\":\"LOBBY\",\"at\":"
                        + (now + 60_000) + "},{\"uuid\":\"" + ME + "\",\"step\":\"kit\",\"at\":1}]}"),
                now);
        assertEquals(2, ev.size());
        assertEquals("lobby", ev.get(0).step());
        assertEquals(now, ev.get(0).at(), "не в будущее");
        assertEquals(now - ProgressController.DAY_MS, ev.get(1).at(), "не старше суток");
        assertThrows(BadRequestResponse.class, () -> ProgressController.parseEvents(
                j("{\"events\":[{\"uuid\":\"" + ME + "\",\"step\":\"fly\"}]}"), now));
        assertThrows(BadRequestResponse.class, () -> ProgressController.parseEvents(j("{\"events\":5}"), now));
    }

    @SuppressWarnings("unchecked")
    @Test
    void funnelResponse() {
        var o = ProgressController.funnel(
                Map.of("a", Set.of("lobby", "vote", "team"), "b", Set.of("lobby", "junk")), 7);
        assertEquals(2, o.get("players"));
        var steps = (List<Map<String, Object>>) o.get("steps");
        assertEquals("lobby", steps.get(0).get("step"));
        assertEquals(2, steps.get(0).get("reached"));
        assertEquals(1, steps.get(2).get("funnel"));
        assertEquals(0, steps.get(5).get("reached"));
    }

    @SuppressWarnings("unchecked")
    @Test
    void retentionResponseAndPlayDay() {
        LocalDate d0 = LocalDate.of(2026, 12, 1);
        var o = ProgressController.retention(
                Map.of("a", d0, "b", d0), Map.of("a", Set.of(d0.plusDays(1))), d0, d0.plusDays(10), 30);
        var d1 = (Map<String, Object>) o.get("d1");
        assertEquals(2, d1.get("cohort"));
        assertEquals(1, d1.get("returned"));
        assertEquals(0.5, d1.get("rate"));
        assertEquals(LocalDate.of(2026, 12, 3), ProgressController.playDay(0, "2026-12-03 23:10:00"));
        assertNull(ProgressController.playDay(0, "garbage"));
        // 21:30 UTC = 00:30 по Москве следующего дня
        long utc = java.time.ZonedDateTime.of(2026, 12, 3, 21, 30, 0, 0, java.time.ZoneOffset.UTC)
                .toInstant()
                .toEpochMilli();
        assertEquals(LocalDate.of(2026, 12, 4), ProgressController.playDay(utc, "2026-12-03 21:30:00"));
    }

    @Test
    void questViewCapsAndMarksDone() {
        var q = WeeklyQuests.forWeek(LocalDate.of(2026, 11, 30)).get(0);
        var v = QuestService.view(q, 99, true);
        assertEquals(q.target(), v.progress());
        assertTrue(v.done());
        assertTrue(v.justDone());
        assertFalse(QuestService.view(q, 0, false).done());
    }

    @Test
    void questLineFromMatchPlayer() {
        MatchResult m = new MatchResult();
        m.mode = "micro";
        m.durationSeconds = 1500;
        MatchPlayer p = new MatchPlayer();
        p.uuid = ME;
        p.team = "BLUE";
        p.kills = 4;
        p.vehicleKills = 2;
        p.captures = 1;
        p.revives = 3;
        p.logisticsPoints = 12;
        var line = QuestService.line(m, p);
        assertEquals(6, line.kills(), "убийства врагов — свои и техникой");
        assertEquals(12, line.logisticsPoints());
        assertTrue(QuestService.played(p));
        p.team = "NONE";
        assertFalse(QuestService.played(p), "не в команде — не играл");
    }
}
