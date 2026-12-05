package com.pwp.api.social;

import static org.junit.jupiter.api.Assertions.*;

import com.pwp.api.social.ChallengeRules.State;
import com.pwp.api.social.ClanRules.Role;
import org.junit.jupiter.api.Test;

class ChallengeRulesTest {
    @Test
    void create() {
        assertEquals("challenges_off", ChallengeRules.createDeny(false, Role.LEADER, 1, 2, false, false));
        assertEquals("not_member", ChallengeRules.createDeny(true, null, 0, 2, false, false));
        assertEquals("no_rights", ChallengeRules.createDeny(true, Role.MEMBER, 1, 2, false, false));
        assertEquals("no_clan", ChallengeRules.createDeny(true, Role.OFFICER, 1, 0, false, false));
        assertEquals("self_challenge", ChallengeRules.createDeny(true, Role.OFFICER, 1, 1, false, false));
        assertEquals("challenge_active", ChallengeRules.createDeny(true, Role.OFFICER, 1, 2, true, false));
        assertEquals("target_busy", ChallengeRules.createDeny(true, Role.OFFICER, 1, 2, false, true));
        assertNull(ChallengeRules.createDeny(true, Role.OFFICER, 1, 2, false, false));
    }

    @Test
    void answerAndStart() {
        assertEquals("challenge_gone", ChallengeRules.answerDeny(State.ACCEPTED, false, 1, Role.LEADER, true));
        assertEquals("challenge_gone", ChallengeRules.answerDeny(State.PENDING, true, 1, Role.LEADER, true));
        assertEquals("no_rights", ChallengeRules.answerDeny(State.PENDING, false, 0, Role.LEADER, true));
        assertEquals("no_rights", ChallengeRules.answerDeny(State.PENDING, false, 1, Role.MEMBER, true));
        assertEquals("no_rights", ChallengeRules.answerDeny(State.PENDING, false, -1, Role.LEADER, true));
        assertNull(ChallengeRules.answerDeny(State.PENDING, false, -1, Role.LEADER, false));
        assertNull(ChallengeRules.answerDeny(State.PENDING, false, 1, Role.OFFICER, true));
        assertTrue(ChallengeRules.expired(State.PENDING, 0, 100, 100));
        assertFalse(ChallengeRules.expired(State.ACCEPTED, 0, 100, 100));
        assertEquals("few_teams", ChallengeRules.startDeny(State.ACCEPTED, true, Role.OFFICER, 1));
        assertEquals("no_rights", ChallengeRules.startDeny(State.ACCEPTED, false, Role.OFFICER, 2));
        assertNull(ChallengeRules.startDeny(State.ACCEPTED, true, Role.OFFICER, 2));
        assertTrue(State.PENDING.active());
        assertFalse(State.DONE.active());
        assertEquals(TournamentRules.MIN_TEAM_SIZE, ChallengeRules.teamSize(0));
    }
}
