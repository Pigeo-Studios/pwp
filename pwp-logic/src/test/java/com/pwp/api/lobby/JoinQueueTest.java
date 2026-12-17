package com.pwp.api.lobby;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class JoinQueueTest {
    @Test
    void fifoWithPriorityFirst() {
        JoinQueue q = new JoinQueue();
        assertEquals(1, q.join("a", false, 0));
        assertEquals(2, q.join("b", false, 10));
        assertEquals(1, q.join("mod", true, 20));
        assertEquals(2, q.position("a"));
        assertEquals(3, q.position("b"));
        assertEquals(0, q.position("nobody"));
        // повторный вход не сбрасывает место
        assertEquals(2, q.join("a", false, 99));
    }

    @Test
    void admitUsesReservedForPriorityThenPublic() {
        JoinQueue q = new JoinQueue();
        q.join("a", false, 0);
        q.join("b", false, 1);
        q.join("mod", true, 2);
        // 0 общих, 1 резервный: проходит только модератор
        assertEquals(List.of("mod"), q.admit(0, 1));
        assertEquals(2, q.size());
        // 1 общий: первый по времени
        assertEquals(List.of("a"), q.admit(1, 0));
        // резерв обычным игрокам не отдаётся
        assertEquals(List.of(), q.admit(0, 5));
        assertTrue(q.contains("b"));
    }

    @Test
    void priorityTakesPublicSlotWhenNoReserve() {
        JoinQueue q = new JoinQueue();
        q.join("a", false, 0);
        q.join("mod", true, 5);
        assertEquals(List.of("mod"), q.admit(1, 0));
    }

    @Test
    void leaveAndExpire() {
        JoinQueue q = new JoinQueue();
        q.join("a", false, 0);
        q.join("b", false, 50_000);
        assertTrue(q.leave("a"));
        assertFalse(q.leave("a"));
        q.join("c", false, 0);
        assertEquals(List.of("c"), q.expire(70_000, 60_000));
        assertEquals(1, q.position("b"));
    }

    @Test
    void partyEntryWaitsForWholeRoomAndHoldsQueue() {
        JoinQueue q = new JoinQueue();
        q.join("party:1", false, 0, 3);
        q.join("solo", false, 10);
        assertEquals(4, q.seats());
        // 2 места: пати не влезает, одиночка за ней не обгоняет
        assertEquals(List.of(), q.admit(2, 0));
        // 3 места: пати целиком
        assertEquals(List.of("party:1"), q.admit(3, 0));
        assertEquals(List.of("solo"), q.admit(1, 0));
    }

    @Test
    void priorityBehindBlockedPartyTakesOnlyReserve() {
        JoinQueue q = new JoinQueue();
        q.join("party:1", false, 0, 4);
        q.join("mod", true, 5);
        // модератор всегда впереди обычных записей; резерв ему, общее место пати не забирает
        assertEquals(List.of("mod"), q.admit(2, 1));
        assertEquals(List.of(), q.admit(2, 0));
        assertEquals(4, q.sizeOf("party:1"));
    }

    @Test
    void splitKeepsPlaceInLine() {
        JoinQueue q = new JoinQueue();
        q.join("party:1", false, 0, 2);
        q.join("solo", false, 10);
        assertTrue(q.split("party:1", List.of("a", "b")));
        assertFalse(q.split("party:1", List.of("a")));
        assertEquals(1, q.position("a"));
        assertEquals(2, q.position("b"));
        assertEquals(3, q.position("solo"));
        assertEquals(List.of("a"), q.admit(1, 0));
    }

    @Test
    void supporterGoesAfterStaffBeforeRegular() {
        JoinQueue q = new JoinQueue();
        q.join("a", JoinQueue.REGULAR, 0);
        q.join("fan", JoinQueue.SUPPORTER, 10);
        q.join("mod", JoinQueue.STAFF, 20);
        q.join("fan2", JoinQueue.rank(false, true), 30);
        assertEquals(List.of("mod", "fan", "fan2", "a"), q.ids());
        // резерв — только персоналу: поддерживающий его не занимает
        assertEquals(List.of("mod"), q.admit(0, 3));
        assertEquals(List.of("fan"), q.admit(1, 3));
        assertEquals(JoinQueue.STAFF, JoinQueue.rank(true, true));
        assertEquals(JoinQueue.REGULAR, JoinQueue.rank(false, false));
    }
}
