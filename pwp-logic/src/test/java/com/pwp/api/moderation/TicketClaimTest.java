package com.pwp.api.moderation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.pwp.api.moderation.TicketClaim.Result;
import com.pwp.api.moderation.TicketClaim.State;
import com.pwp.api.security.AccessLevel;
import org.junit.jupiter.api.Test;

class TicketClaimTest {
    private static final State FREE = new State("", null);
    private static final State ANNA = new State("Anna", null);

    @Test
    void someoneElsesTicketIsNotTakenSilently() {
        assertEquals(Result.OK, TicketClaim.take(FREE, "Bob", AccessLevel.HELPER, false));
        assertEquals(Result.ALREADY, TicketClaim.take(ANNA, "anna", AccessLevel.HELPER, false));
        assertEquals(Result.TAKEN, TicketClaim.take(ANNA, "Bob", AccessLevel.ADMIN, false));
        assertEquals(Result.OK, TicketClaim.take(ANNA, "Bob", AccessLevel.HELPER, true));
        assertEquals(Result.NOT_YOURS, TicketClaim.release(ANNA, "Bob", false));
        assertEquals(Result.OK, TicketClaim.release(ANNA, "Anna", false));
        assertEquals(Result.ALREADY, TicketClaim.release(FREE, "Anna", false));
    }

    @Test
    void escalatedTicketWaitsForHigherLevel() {
        State up = new State(TicketClaim.ESCALATED + "Anna", AccessLevel.ADMIN);
        assertEquals(Result.HIGHER, TicketClaim.take(up, "Bob", AccessLevel.MODERATOR, false));
        assertEquals(Result.HIGHER, TicketClaim.take(up, "Bob", AccessLevel.MODERATOR, true));
        assertEquals(Result.OK, TicketClaim.take(up, "Bob", AccessLevel.ADMIN, false));
        // старая метка без уровня — модератору, как было
        State legacy = new State(TicketClaim.ESCALATED + "Anna", null);
        assertEquals(Result.OK, TicketClaim.take(legacy, "Bob", AccessLevel.MODERATOR, false));
        assertEquals(Result.HIGHER, TicketClaim.take(legacy, "Bob", AccessLevel.HELPER, false));
        assertEquals("Anna", TicketClaim.escalatedBy(up.claimedBy()));
    }

    @Test
    void escalateGoesOneStepUpWithReason() {
        assertEquals(AccessLevel.MODERATOR, TicketClaim.target(AccessLevel.HELPER));
        assertEquals(AccessLevel.ADMIN, TicketClaim.target(AccessLevel.MODERATOR));
        assertEquals(AccessLevel.OWNER, TicketClaim.target(AccessLevel.ADMIN));
        assertNull(TicketClaim.target(AccessLevel.OWNER));

        assertEquals(Result.TOP, TicketClaim.escalate(FREE, "Boss", AccessLevel.OWNER, "x", false));
        assertEquals(Result.REASON, TicketClaim.escalate(FREE, "Bob", AccessLevel.HELPER, " ", false));
        assertEquals(Result.OK, TicketClaim.escalate(FREE, "Bob", AccessLevel.HELPER, "читы", false));
        assertEquals(Result.OK, TicketClaim.escalate(ANNA, "Anna", AccessLevel.HELPER, "читы", false));
        assertEquals(Result.TAKEN, TicketClaim.escalate(ANNA, "Bob", AccessLevel.HELPER, "читы", false));

        State toMod = new State(TicketClaim.ESCALATED + "Bob", AccessLevel.MODERATOR);
        assertEquals(Result.ALREADY, TicketClaim.escalate(toMod, "Cid", AccessLevel.HELPER, "ещё", false));
        assertEquals(Result.OK, TicketClaim.escalate(toMod, "Mod", AccessLevel.MODERATOR, "бан навсегда", false));
        assertEquals("ticket_taken", Result.TAKEN.code());
    }
}
