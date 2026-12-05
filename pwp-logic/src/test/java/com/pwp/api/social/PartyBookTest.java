package com.pwp.api.social;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pigeostudios.pwp.warfare.match.SquadPick;
import com.pwp.api.social.PartyBook.Presence;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

class PartyBookTest {
    private static final String D = PartyBook.DENY;

    private static PartyBook book() {
        return new PartyBook(new Random(42));
    }

    @Test
    void sizeMatchesSquad() {
        assertEquals(SquadPick.MAX_MEMBERS, PartyBook.MAX_SIZE);
    }

    @Test
    void inviteCreatesPartyAndAcceptJoins() {
        PartyBook b = book();
        assertNull(b.invite("a", "Alice", "b", true, false, 0));
        assertTrue(b.isLeader("a"));
        assertNotNull(b.inviteOf("b", 10));
        assertNull(b.accept("b", "Bob", 10));
        assertEquals(List.of("a", "b"), b.partyOf("b").memberIds());
        assertNull(b.inviteOf("b", 10));
        // повторно принять нечего
        assertEquals(D + "expired", b.accept("b", "Bob", 11));
    }

    @Test
    void inviteDenials() {
        PartyBook b = book();
        assertEquals(D + "bot", b.invite("a", "A", "bot", true, true, 0));
        assertEquals(D + "self", b.invite("a", "A", "a", true, false, 0));
        assertEquals(D + "offline", b.invite("a", "A", "b", false, false, 0));
        assertNull(b.invite("a", "A", "b", true, false, 0));
        assertEquals(D + "already_sent", b.invite("a", "A", "b", true, false, 5));
        b.accept("b", "B", 6);
        assertEquals(D + "already_member", b.invite("a", "A", "b", true, false, 7));
        assertEquals(D + "not_leader", b.invite("b", "B", "c", true, false, 7));
    }

    @Test
    void inviteExpires() {
        PartyBook b = book();
        b.invite("a", "A", "b", true, false, 0);
        assertNull(b.inviteOf("b", PartyBook.INVITE_TTL_TICKS));
        assertEquals(D + "expired", b.accept("b", "B", PartyBook.INVITE_TTL_TICKS));
    }

    @Test
    void fullPartyRefuses() {
        PartyBook b = book();
        b.create("l", "L");
        String code = b.partyOf("l").code;
        for (int i = 1; i < PartyBook.MAX_SIZE; i++) assertNull(b.joinByCode("p" + i, "P" + i, code));
        assertEquals(D + "full", b.joinByCode("late", "Late", code));
        assertEquals(D + "full", b.invite("l", "L", "late", true, false, 0));
    }

    @Test
    void codeNormalizationAndRotation() {
        PartyBook b = book();
        b.create("a", "A");
        String code = b.partyOf("a").code;
        assertEquals(PartyBook.CODE_LEN, code.length());
        String typed = code.substring(0, 3).toLowerCase() + "-" + code.substring(3);
        assertNull(b.joinByCode("b", "B", typed));
        assertEquals(D + "bad_code", b.joinByCode("c", "C", "OOOOOO")); // O нет в алфавите
        assertNull(b.newCode("a"));
        assertNotEquals(code, b.partyOf("a").code);
        assertEquals(D + "bad_code", b.joinByCode("c", "C", code));
        assertEquals(D + "not_leader", b.newCode("b"));
    }

    @Test
    void acceptingMovesFromOldParty() {
        PartyBook b = book();
        b.create("x", "X");
        b.joinByCode("y", "Y", b.partyOf("x").code);
        b.invite("a", "A", "y", true, false, 0);
        assertNull(b.accept("y", "Y", 1));
        assertEquals(List.of("x"), b.partyOf("x").memberIds());
        assertEquals(List.of("a", "y"), b.partyOf("a").memberIds());
    }

    @Test
    void leaderLeavingPassesLeadAndLastDisbands() {
        PartyBook b = book();
        b.create("a", "A");
        String code = b.partyOf("a").code;
        b.joinByCode("b", "B", code);
        b.joinByCode("c", "C", code);
        assertNull(b.leave("a"));
        assertEquals("b", b.partyOf("c").leader);
        b.leave("b");
        b.leave("c");
        assertNull(b.partyOf("c"));
        assertEquals(D + "bad_code", b.joinByCode("d", "D", code));
    }

    @Test
    void kickPromoteDisband() {
        PartyBook b = book();
        b.create("a", "A");
        String code = b.partyOf("a").code;
        b.joinByCode("b", "B", code);
        b.joinByCode("c", "C", code);
        assertEquals(D + "not_leader", b.kick("b", "c"));
        assertNull(b.kick("a", "c"));
        assertNull(b.partyOf("c"));
        assertNull(b.promote("a", "b"));
        assertTrue(b.isLeader("b"));
        assertEquals(D + "not_leader", b.disband("a"));
        assertNull(b.disband("b"));
        assertNull(b.partyOf("a"));
        assertNull(b.partyOf("b"));
    }

    @Test
    void offlineMembersDropAfterGraceAndLeaderPasses() {
        PartyBook b = book();
        b.create("a", "A");
        String code = b.partyOf("a").code;
        b.joinByCode("b", "B", code);
        b.joinByCode("c", "C", code);
        b.presence("b", Presence.MATCH, 0);
        b.presence("a", Presence.OFFLINE, 0);
        b.tick(PartyBook.LEADER_GRACE_TICKS - 1);
        assertTrue(b.isLeader("a"));
        b.tick(PartyBook.LEADER_GRACE_TICKS);
        assertTrue(b.isLeader("b"), "лидерство — первому на связи по порядку");
        // вернулся — снова в пати, но уже не лидер
        b.presence("a", Presence.LOBBY, 100);
        b.presence("c", Presence.OFFLINE, 200);
        assertEquals(List.of(), b.tick(200 + PartyBook.OFFLINE_GRACE_TICKS - 1));
        assertEquals(List.of("c"), b.tick(200 + PartyBook.OFFLINE_GRACE_TICKS));
        assertEquals(List.of("a", "b"), b.partyOf("a").memberIds());
    }

    @Test
    void revisionGrowsOnChanges() {
        PartyBook b = book();
        int r0 = b.revision();
        b.create("a", "A");
        int r1 = b.revision();
        assertTrue(r1 > r0);
        b.presence("a", Presence.LOBBY, 0); // без изменений
        assertEquals(r1, b.revision());
        b.presence("a", Presence.MATCH, 0);
        assertTrue(b.revision() > r1);
    }

    @Test
    void limitsFromSettingsShrinkPartyAndInviteTime() {
        PartyBook b = new PartyBook(new java.util.Random(1));
        b.limits(3, 200, 400);
        assertEquals(3, b.maxSize());
        b.create("a", "A");
        String code = b.partyOf("a").code;
        assertNull(b.joinByCode("b", "B", code));
        assertNull(b.joinByCode("c", "C", code));
        assertEquals(PartyBook.DENY + "full", b.joinByCode("d", "D", code));
        b.limits(50, 1, 1);
        assertEquals(PartyBook.MAX_SIZE, b.maxSize());
    }
}
