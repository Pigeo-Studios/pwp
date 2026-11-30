package com.pwp.api.moderation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class ModerationRulesTest {
    private static final long NOW = 100L * 86_400_000L;

    private static TicketRules.Past past(boolean openSame, int messages, int open, int hour, long closedAt) {
        return new TicketRules.Past(openSame, messages, open, hour, closedAt);
    }

    @Test
    void repeatOnSameTargetMergesInsteadOfNewTicket() {
        assertEquals(TicketRules.Decision.CREATE, TicketRules.decide(false, TicketRules.Past.NONE, NOW));
        assertEquals(TicketRules.Decision.MERGE, TicketRules.decide(false, past(true, 0, 5, 10, 0), NOW));
        assertEquals(
                TicketRules.Decision.LIMIT_MESSAGES,
                TicketRules.decide(false, past(true, TicketRules.MESSAGES_MAX, 1, 1, 0), NOW));
    }

    @Test
    void floodAndRepeatAfterCloseAreRefused() {
        assertEquals(
                TicketRules.Decision.LIMIT_OPEN,
                TicketRules.decide(false, past(false, 0, TicketRules.OPEN_MAX, 0, 0), NOW));
        assertEquals(
                TicketRules.Decision.LIMIT_RATE,
                TicketRules.decide(false, past(false, 0, 0, TicketRules.NEW_PER_HOUR_MAX, 0), NOW));
        assertEquals(
                TicketRules.Decision.LIMIT_RECENT, TicketRules.decide(false, past(false, 0, 0, 0, NOW - 1000), NOW));
        assertEquals(
                TicketRules.Decision.CREATE,
                TicketRules.decide(false, past(false, 0, 0, 0, NOW - TicketRules.SAME_TARGET_AFTER_CLOSE_MS), NOW));
        // автоматические жалобы не упираются в лимиты, но тоже склеиваются
        assertEquals(TicketRules.Decision.CREATE, TicketRules.decide(true, past(false, 0, 99, 99, NOW), NOW));
        assertEquals(TicketRules.Decision.MERGE, TicketRules.decide(true, past(true, 0, 0, 0, 0), NOW));
    }

    @Test
    void verdictAndTextParsing() {
        assertEquals(TicketRules.Verdict.CLEAN, TicketRules.Verdict.parse("clean"));
        assertEquals(null, TicketRules.Verdict.parse("DROP"));
        assertEquals(TicketRules.Decision.LIMIT_OPEN, TicketRules.Decision.parse("limit_open"));
        assertEquals("a b", TicketRules.clean("  a\nb ", 10));
        assertEquals("abc", TicketRules.clean("abcdef", 3));
        assertEquals("", TicketRules.clean(null, 3));
    }

    private static ReportCases.Ticket ticket(
            long id, String kind, String reporter, String target, String reason, List<ReportCases.Message> messages) {
        return new ReportCases.Ticket(
                id,
                kind,
                "match_01",
                reporter + "-u",
                reporter,
                target.isEmpty() ? "" : target + "-u",
                target,
                reason,
                "",
                1,
                id * 1000,
                id * 1000,
                "open",
                "",
                "",
                "",
                messages);
    }

    @Test
    void reportsOnOnePlayerBecomeOneCaseAndHelpComesFirst() {
        List<ReportCases.Ticket> all = List.of(
                ticket(1, "report", "Alex", "Bad", "teamkill", List.of()),
                ticket(2, "report", "Steve", "Bad", "cheat", List.of()),
                ticket(3, "report", "Steve", "Bad", "cheat", List.of()),
                ticket(4, "report", "Kate", "Loud", "toxic", List.of()),
                ticket(5, "help", "Kate", "", "help", List.of()));
        List<ReportCases.Case> cases = ReportCases.group(all);
        assertEquals(3, cases.size());
        assertTrue(cases.get(0).help());
        assertTrue(cases.get(0).awaitingReply());
        ReportCases.Case bad = cases.get(1);
        assertEquals("Bad", bad.subject());
        assertEquals(List.of(3L, 2L, 1L), bad.ids());
        assertEquals(2, bad.reporters());
        assertEquals("cheat", bad.topReason());
        // Alex — тимкилл 3, Steve — читы 5 (два раза всё равно 5)
        assertEquals(8, bad.score());
        assertEquals("Loud", cases.get(2).subject());
    }

    @Test
    void answeredHelpSinksBelowReports() {
        var answered =
                ticket(1, "help", "Kate", "", "help", List.of(new ReportCases.Message("Max", true, "смотрю", 5)));
        var report = ticket(2, "report", "Alex", "Bad", "spam", List.of());
        List<ReportCases.Case> cases = ReportCases.group(List.of(answered, report));
        assertFalse(cases.get(0).help());
        assertFalse(cases.get(1).awaitingReply());
    }

    @Test
    void adviceClimbsTheLadder() {
        var none = List.<ModerationAdvice.Past>of();
        assertEquals(ModerationAdvice.Step.WARN, ModerationAdvice.suggest("toxic", none, NOW));
        assertEquals(ModerationAdvice.Step.OBSERVE, ModerationAdvice.suggest("cheat", none, NOW));
        var warned = List.of(new ModerationAdvice.Past("WARN", NOW - 1000));
        assertEquals(ModerationAdvice.Step.MUTE, ModerationAdvice.suggest("toxic", warned, NOW));
        assertEquals(ModerationAdvice.Step.KICK, ModerationAdvice.suggest("teamkill", warned, NOW));
        // старое и автоматическое не в счёт
        var old = List.of(
                new ModerationAdvice.Past("WARN", NOW - ModerationAdvice.WINDOW_MS - 1),
                new ModerationAdvice.Past("TEAMKILL", NOW));
        assertEquals(ModerationAdvice.Step.WARN, ModerationAdvice.suggest("teamkill", old, NOW));
        var bans = List.of(new ModerationAdvice.Past("BAN", NOW - 1), new ModerationAdvice.Past("BAN", NOW - 2));
        assertEquals(ModerationAdvice.Step.BAN_30D, ModerationAdvice.suggest("grief", bans, NOW));
    }
}
