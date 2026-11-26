package com.pwp.api.lobby;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class VoteEarlyEndTest {

    @Test
    void endsWhenEveryoneVotedAfterGrace() {
        assertTrue(VoteEarlyEnd.shouldEnd(3, 3, 1000, 1000 + VoteEarlyEnd.GRACE_MS));
        assertTrue(VoteEarlyEnd.shouldEnd(4, 3, 1000, 10_000)); // вышедший игрок успел проголосовать
    }

    @Test
    void waitsForGraceToAllowChangingVote() {
        assertFalse(VoteEarlyEnd.shouldEnd(3, 3, 1000, 1000 + VoteEarlyEnd.GRACE_MS - 1));
    }

    @Test
    void doesNotEndWhileSomeoneHasNotVoted() {
        assertFalse(VoteEarlyEnd.shouldEnd(2, 3, 1000, 100_000));
    }

    @Test
    void emptyLobbyOrNoVotesNeverEnds() {
        assertFalse(VoteEarlyEnd.shouldEnd(0, 0, 0, 100_000));
        assertFalse(VoteEarlyEnd.shouldEnd(0, 1, 0, 100_000));
    }
}
