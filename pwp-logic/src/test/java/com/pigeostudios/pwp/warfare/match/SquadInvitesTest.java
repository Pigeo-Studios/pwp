package com.pigeostudios.pwp.warfare.match;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

class SquadInvitesTest {
    private static final String K = "pwpwarfare.msg.squad.invite.";

    @Test
    void inviteRules() {
        assertNull(SquadInvites.inviteDeny(true, true, false, true, false, 3, false));
        assertEquals(K + "not_leader", SquadInvites.inviteDeny(false, true, false, true, false, 3, false));
        assertEquals(K + "offline", SquadInvites.inviteDeny(true, false, false, true, false, 3, false));
        assertEquals(K + "self", SquadInvites.inviteDeny(true, true, true, true, true, 3, false));
        assertEquals(K + "other_team", SquadInvites.inviteDeny(true, true, false, false, false, 3, false));
        assertEquals(K + "already_member", SquadInvites.inviteDeny(true, true, false, true, true, 3, false));
        assertEquals(
                "pwpwarfare.msg.squad.full",
                SquadInvites.inviteDeny(true, true, false, true, false, SquadPick.MAX_MEMBERS, false));
        assertEquals(K + "already_sent", SquadInvites.inviteDeny(true, true, false, true, false, 3, true));
    }

    @Test
    void acceptRulesIgnoreLock() {
        var inv = new SquadInvites.Invite(4, "Leader", 1000 + SquadInvites.TTL_TICKS);
        // замок не входит в правило: приглашённый вступает и в закрытый отряд
        assertNull(SquadInvites.acceptDeny(inv, 1000, true, true, 8));
        assertEquals(K + "expired", SquadInvites.acceptDeny(null, 1000, true, true, 2));
        assertEquals(K + "expired", SquadInvites.acceptDeny(inv, 1000 + SquadInvites.TTL_TICKS, true, true, 2));
        assertEquals(K + "squad_gone", SquadInvites.acceptDeny(inv, 1000, false, true, 2));
        assertEquals(K + "other_team_squad", SquadInvites.acceptDeny(inv, 1000, true, false, 2));
        assertEquals("pwpwarfare.msg.squad.full", SquadInvites.acceptDeny(inv, 1000, true, true, 9));
    }

    @Test
    void bookLifecycle() {
        var book = new SquadInvites.Book();
        book.put("Friend", 1, "A", 0);
        assertNotNull(book.get("Friend", 1, 10));
        assertNull(book.get("Friend", 2, 10)); // в другой отряд не звали
        // новое приглашение заменяет старое
        book.put("Friend", 2, "B", 100);
        assertNull(book.get("Friend", 1, 110));
        assertEquals("B", book.get("Friend", 2, 110).inviter());
        assertEquals(60, book.get("Friend", 2, 100).secondsLeft(100));
        assertEquals(1, book.get("Friend", 2, 100).secondsLeft(100 + SquadInvites.TTL_TICKS - 1));
        // истекло — снимается при чтении
        assertNull(book.get("Friend", 2, 100 + SquadInvites.TTL_TICKS));
        assertEquals(0, book.size());
        // ответ снимает
        book.put("X", 3, "A", 0);
        assertNotNull(book.take("X", 3));
        assertNull(book.take("X", 3));
        // распущенный отряд и истечение
        book.put("Y", 5, "A", 0);
        book.put("Z", 6, "A", 0);
        book.removeSquad(5);
        assertNull(book.get("Y", 5, 1));
        assertEquals(1, book.expire(SquadInvites.TTL_TICKS));
        assertEquals(0, book.size());
    }
}
