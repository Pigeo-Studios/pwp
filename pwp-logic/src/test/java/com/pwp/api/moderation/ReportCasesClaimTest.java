package com.pwp.api.moderation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pwp.api.security.AccessLevel;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Кнопки «кто ведёт» в F6 и строки карточки: те же правила, что у сайта ({@link TicketClaim}). */
class ReportCasesClaimTest {

    private static ReportCases.Ticket ticket(long id, String claimedBy, long at, String to, String why) {
        return new ReportCases.Ticket(
                id,
                "report",
                "match_01",
                "a-u",
                "Alex",
                "bad-u",
                "Bad",
                "teamkill",
                "",
                1,
                id,
                id,
                "open",
                claimedBy,
                "",
                "",
                List.of(),
                at,
                to,
                why);
    }

    private static ReportCases.Case one(ReportCases.Ticket... t) {
        List<ReportCases.Case> cases = ReportCases.group(List.of(t));
        assertEquals(1, cases.size());
        return cases.get(0);
    }

    @Test
    void freeCaseIsTakenAndEscalatedOneStepUp() {
        ReportCases.Controls c = ReportCases.controls(one(ticket(1, "", 0, "", "")), "Max", AccessLevel.HELPER, true);
        assertEquals(ReportCases.Take.TAKE, c.take());
        assertEquals(AccessLevel.MODERATOR, c.escalateTo());
        assertFalse(c.escalateForce());
    }

    @Test
    void ownCaseIsReleasedIgnoringNickCase() {
        ReportCases.Controls c =
                ReportCases.controls(one(ticket(1, "max", 5, "", "")), "Max", AccessLevel.MODERATOR, true);
        assertEquals(ReportCases.Take.RELEASE, c.take());
        assertEquals(AccessLevel.ADMIN, c.escalateTo());
        assertFalse(c.escalateForce());
    }

    @Test
    void someoneElsesCaseNeedsTakeOver() {
        ReportCases.Controls c =
                ReportCases.controls(one(ticket(1, "Kate", 5, "", "")), "Max", AccessLevel.MODERATOR, true);
        assertEquals(ReportCases.Take.TAKE_OVER, c.take());
        assertEquals(AccessLevel.ADMIN, c.escalateTo());
        assertTrue(c.escalateForce());
    }

    @Test
    void escalatedCaseWaitsForItsLevel() {
        ReportCases.Case up = one(ticket(1, TicketClaim.ESCALATED + "Ann", 7, "ADMIN", "нужен бан"));
        ReportCases.Controls mod = ReportCases.controls(up, "Max", AccessLevel.MODERATOR, true);
        assertEquals(ReportCases.Take.WAITS, mod.take());
        // ждёт администратора — модератору передавать туда же незачем
        assertNull(mod.escalateTo());
        ReportCases.Controls admin = ReportCases.controls(up, "Boss", AccessLevel.ADMIN, true);
        assertEquals(ReportCases.Take.TAKE, admin.take());
        assertEquals(AccessLevel.OWNER, admin.escalateTo());
        assertFalse(admin.escalateForce());
    }

    @Test
    void oldEscalationWithoutLevelWaitsForModerator() {
        ReportCases.Case up = one(ticket(1, TicketClaim.ESCALATED + "Ann", 7, "", ""));
        assertEquals(AccessLevel.MODERATOR, up.claimState().waitsFor());
        assertEquals(
                ReportCases.Take.WAITS,
                ReportCases.controls(up, "Bob", AccessLevel.HELPER, true).take());
    }

    @Test
    void noEscalateWithoutPermissionOrAboveOwner() {
        ReportCases.Case free = one(ticket(1, "", 0, "", ""));
        assertNull(
                ReportCases.controls(free, "Max", AccessLevel.MODERATOR, false).escalateTo());
        assertNull(ReportCases.controls(free, "Max", AccessLevel.OWNER, true).escalateTo());
        assertNull(ReportCases.controls(free, "Max", AccessLevel.PLAYER, true).escalateTo());
    }

    @Test
    void caseShowsWhenTakenAndWhyEscalated() {
        ReportCases.Case c =
                one(ticket(2, "", 0, "", ""), ticket(1, TicketClaim.ESCALATED + "Ann", 42, "ADMIN", "нужен бан"));
        assertEquals(TicketClaim.ESCALATED + "Ann", c.claimedBy());
        assertEquals(42L, c.claimedAt());
        assertEquals("нужен бан", c.escalateReason());
        assertEquals(AccessLevel.ADMIN, c.claimState().waitsFor());
        // взяли после передачи: причина остаётся видна
        ReportCases.Case taken = one(ticket(1, "Boss", 50, "ADMIN", "нужен бан"));
        assertEquals("нужен бан", taken.escalateReason());
        assertFalse(taken.claimState().escalated());
    }
}
