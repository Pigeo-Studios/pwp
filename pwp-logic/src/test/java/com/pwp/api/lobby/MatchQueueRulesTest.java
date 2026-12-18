package com.pwp.api.lobby;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pwp.api.lobby.MatchQueueRules.Drop;
import com.pwp.api.lobby.MatchQueueRules.Leave;
import org.junit.jupiter.api.Test;

class MatchQueueRulesTest {

    @Test
    void tickKeepsQueueOnlyWhilePlaying() {
        assertNull(MatchQueueRules.onTick(true, true, false));
        assertEquals(Drop.STOPPING, MatchQueueRules.onTick(true, false, true));
        assertEquals(Drop.GONE, MatchQueueRules.onTick(false, false, false));
        // ещё не идёт (запуск) — очереди там быть не должно, но если есть — снять с общей причиной
        assertEquals(Drop.GONE, MatchQueueRules.onTick(true, false, false));
    }

    @Test
    void deadServerReason() {
        assertEquals(Drop.ENDED, MatchQueueRules.serverDied(true));
        assertEquals(Drop.CRASHED, MatchQueueRules.serverDied(false));
    }

    @Test
    void everyDropHasOwnLangKey() {
        java.util.Set<String> keys = new java.util.HashSet<>();
        for (Drop d : Drop.values()) {
            assertTrue(d.key().startsWith("pwp_lobby.msg."), d.name());
            keys.add(d.key());
        }
        assertEquals(Drop.values().length, keys.size());
    }

    @Test
    void leaveSoloFirstPartyOnlyByLeader() {
        assertEquals(Leave.SOLO, MatchQueueRules.leave(true, false, false));
        // после «По одному» своя запись есть — снимается своя, пати не трогается
        assertEquals(Leave.SOLO, MatchQueueRules.leave(true, true, true));
        assertEquals(Leave.PARTY, MatchQueueRules.leave(false, true, true));
        assertEquals(Leave.NOT_LEADER, MatchQueueRules.leave(false, true, false));
        assertEquals(Leave.NOT_QUEUED, MatchQueueRules.leave(false, false, true));
        assertEquals(Leave.NOT_QUEUED, MatchQueueRules.leave(false, false, false));
    }

    @Test
    void transferOverflowKeepsLobbyOrderAndStaffReserve() {
        // переброс в матч при нехватке мест (MatchAllocator.queueOverflow): порядок — как в лобби, персонал — в резерв
        JoinQueue order = new JoinQueue();
        order.join("a", JoinQueue.REGULAR, 0);
        order.join("b", JoinQueue.REGULAR, 1);
        order.join("mod", JoinQueue.STAFF, 2);
        order.join("c", JoinQueue.SUPPORTER, 3);
        order.join("d", JoinQueue.REGULAR, 4);
        assertEquals(java.util.List.of("mod", "c", "a"), order.admit(2, 1));
        assertEquals(java.util.List.of("b", "d"), order.ids());
    }

    @Test
    void memberOfQueuedPartyDoesNotQueueTwice() {
        assertTrue(MatchQueueRules.joinCoveredByParty(true, false, false));
        assertFalse(MatchQueueRules.joinCoveredByParty(true, true, false)); // лидер ведёт пати сам
        assertFalse(MatchQueueRules.joinCoveredByParty(false, false, false));
        assertFalse(MatchQueueRules.joinCoveredByParty(true, false, true)); // уже стоит своей записью
    }
}
