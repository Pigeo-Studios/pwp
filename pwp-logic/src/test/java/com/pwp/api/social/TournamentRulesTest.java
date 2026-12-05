package com.pwp.api.social;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pwp.api.social.ClanRules.Role;
import com.pwp.api.social.TournamentRules.Kind;
import com.pwp.api.social.TournamentRules.Status;
import org.junit.jupiter.api.Test;

class TournamentRulesTest {
    @Test
    void transitions() {
        assertNull(TournamentRules.transitionDeny(Status.DRAFT, Status.REGISTRATION, 0));
        assertEquals("few_teams", TournamentRules.transitionDeny(Status.REGISTRATION, Status.LOCKED, 1));
        assertNull(TournamentRules.transitionDeny(Status.REGISTRATION, Status.LOCKED, 2));
        assertNull(TournamentRules.transitionDeny(Status.LOCKED, Status.RUNNING, 2));
        assertEquals("bad_status", TournamentRules.transitionDeny(Status.DRAFT, Status.RUNNING, 8));
        assertEquals("bad_status", TournamentRules.transitionDeny(Status.FINISHED, Status.CANCELLED, 8));
        assertEquals(Status.DRAFT, Status.of("junk"));
    }

    @Test
    void registration() {
        assertNull(TournamentRules.registerDeny(Status.REGISTRATION, Kind.OPEN, 3, 8, false, null, false));
        assertEquals("closed", TournamentRules.registerDeny(Status.LOCKED, Kind.OPEN, 3, 8, false, null, false));
        assertEquals("full", TournamentRules.registerDeny(Status.REGISTRATION, Kind.OPEN, 8, 8, false, null, false));
        assertEquals(
                "already_in_team",
                TournamentRules.registerDeny(Status.REGISTRATION, Kind.OPEN, 1, 8, true, null, false));
        assertEquals("no_clan", TournamentRules.registerDeny(Status.REGISTRATION, Kind.CLAN, 1, 8, false, null, false));
        assertEquals(
                "not_officer",
                TournamentRules.registerDeny(Status.REGISTRATION, Kind.CLAN, 1, 8, false, Role.MEMBER, false));
        assertEquals(
                "clan_registered",
                TournamentRules.registerDeny(Status.REGISTRATION, Kind.CLAN, 1, 8, false, Role.LEADER, true));
        assertNull(TournamentRules.registerDeny(Status.REGISTRATION, Kind.CLAN, 1, 0, false, Role.OFFICER, false));
    }

    @Test
    void rosterRules() {
        assertNull(TournamentRules.joinDeny(Status.REGISTRATION, false, 3, 5, true));
        assertEquals("roster_full", TournamentRules.joinDeny(Status.REGISTRATION, false, 10, 5, true));
        assertEquals("bad_code", TournamentRules.joinDeny(Status.REGISTRATION, false, 1, 5, false));
        assertEquals("roster_locked", TournamentRules.leaveDeny(Status.RUNNING));
        assertTrue(TournamentRules.ready(5, 5));
        assertFalse(TournamentRules.ready(4, 5));
        assertEquals(2, TournamentRules.minToStart(5));
        assertEquals("Red Bears", TournamentRules.normalizeTeamName(" Red  Bears "));
        assertNull(TournamentRules.normalizeTeamName("ab"));
    }

    @Test
    void codesAndLaunch() {
        assertEquals("ABC234", TournamentRules.normalizeCode(" abc-234 "));
        assertNull(TournamentRules.normalizeCode("ABC10O"));
        assertNull(TournamentRules.normalizeCode("ABC"));
        assertTrue(TournamentRules.canLaunch(2, 2, 5));
        assertFalse(TournamentRules.canLaunch(2, 1, 5));
        assertTrue(TournamentRules.canLaunch(1, 1, 2));
    }
}
