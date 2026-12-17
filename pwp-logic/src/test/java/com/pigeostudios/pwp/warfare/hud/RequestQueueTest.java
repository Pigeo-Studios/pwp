package com.pigeostudios.pwp.warfare.hud;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.pigeostudios.pwp.warfare.hud.RequestQueue.Kind;
import org.junit.jupiter.api.Test;

class RequestQueueTest {
    @Test
    void urgentFirst() {
        assertEquals(Kind.ART, RequestQueue.top(true, true, true, true));
        assertEquals(Kind.INVITE, RequestQueue.top(false, true, true, true));
        assertEquals(Kind.CMD_VOTE, RequestQueue.top(false, false, true, true));
        assertEquals(Kind.START_VOTE, RequestQueue.top(false, false, false, true));
        assertNull(RequestQueue.top(false, false, false, false));
    }

    @Test
    void waitingCountsTheRest() {
        assertEquals(3, RequestQueue.waiting(true, true, true, true));
        assertEquals(0, RequestQueue.waiting(false, true, false, false));
        assertEquals(0, RequestQueue.waiting(false, false, false, false));
    }

    @Test
    void duelAfterSquadInviteBeforeVotes() {
        assertEquals(Kind.INVITE, RequestQueue.top(false, true, true, true, true));
        assertEquals(Kind.DUEL, RequestQueue.top(false, false, true, true, true));
        assertEquals(Kind.CMD_VOTE, RequestQueue.top(false, false, false, true, true));
        assertEquals(1, RequestQueue.waiting(false, true, true, false, false));
        assertEquals(0, RequestQueue.waiting(false, false, true, false, false));
    }
}
