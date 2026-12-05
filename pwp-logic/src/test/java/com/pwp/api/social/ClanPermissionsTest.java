package com.pwp.api.social;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pwp.api.social.ClanPermissions.Capacity;
import com.pwp.api.social.ClanPermissions.MenuItem;
import com.pwp.api.social.ClanRules.Action;
import com.pwp.api.social.ClanRules.Role;
import java.util.List;
import org.junit.jupiter.api.Test;

class ClanPermissionsTest {
    private static final Capacity ROOM = new Capacity(0, 5, 0, 2);

    @Test
    void deputyIsBetweenOfficerAndLeader() {
        assertEquals(Role.DEPUTY, Role.of("deputy"));
        assertTrue(Role.DEPUTY.atLeast(Role.OFFICER));
        assertFalse(Role.DEPUTY.atLeast(Role.LEADER));
        assertEquals("pwp_core.clan.role.deputy", Role.DEPUTY.labelKey());
        assertEquals(Role.MEMBER, Role.of("WHO"));
    }

    @Test
    void clanWideActionsByRank() {
        for (Action a : List.of(Action.INVITE, Action.SET_MOTD, Action.VIEW_JOURNAL)) {
            assertEquals("no_rights", ClanPermissions.deny(a, Role.MEMBER, null), a.name());
            assertNull(ClanPermissions.deny(a, Role.OFFICER, null), a.name());
        }
        for (Action a : List.of(Action.EDIT, Action.SET_POLICY, Action.SET_COLOR, Action.DISCORD)) {
            assertEquals("no_rights", ClanPermissions.deny(a, Role.OFFICER, null), a.name());
            assertNull(ClanPermissions.deny(a, Role.DEPUTY, null), a.name());
        }
        for (Action a : List.of(Action.RENAME, Action.DISBAND)) {
            assertEquals("no_rights", ClanPermissions.deny(a, Role.DEPUTY, null), a.name());
            assertNull(ClanPermissions.deny(a, Role.LEADER, null), a.name());
        }
        assertEquals("leader_leave", ClanPermissions.deny(Action.LEAVE, Role.LEADER, null));
        assertNull(ClanPermissions.deny(Action.LEAVE, Role.DEPUTY, null));
        assertEquals("not_member", ClanPermissions.deny(Action.INVITE, null, null));
    }

    @Test
    void nobodyTouchesEqualOrSenior() {
        for (Action a : List.of(Action.KICK, Action.MUTE, Action.UNMUTE)) {
            for (Role actor : Role.values()) {
                for (Role target : Role.values()) {
                    String d = ClanPermissions.deny(a, actor, target);
                    boolean ok = actor.atLeast(Role.OFFICER) && actor.ordinal() > target.ordinal();
                    assertEquals(ok, d == null, a + " " + actor + "→" + target + ": " + d);
                }
            }
        }
        assertEquals("kick_leader", ClanPermissions.deny(Action.KICK, Role.DEPUTY, Role.LEADER));
        assertEquals("outranked", ClanPermissions.deny(Action.MUTE, Role.OFFICER, Role.OFFICER));
        assertEquals("not_member", ClanPermissions.deny(Action.KICK, Role.LEADER, null));
    }

    @Test
    void promoteOnlyBelowOwnRank() {
        assertNull(ClanPermissions.deny(Action.PROMOTE, Role.LEADER, Role.MEMBER));
        assertNull(ClanPermissions.deny(Action.PROMOTE, Role.LEADER, Role.OFFICER));
        assertEquals("bad_target", ClanPermissions.deny(Action.PROMOTE, Role.LEADER, Role.DEPUTY));
        assertNull(ClanPermissions.deny(Action.PROMOTE, Role.DEPUTY, Role.MEMBER));
        assertEquals("no_rights", ClanPermissions.deny(Action.PROMOTE, Role.DEPUTY, Role.OFFICER));
        assertEquals("no_rights", ClanPermissions.deny(Action.PROMOTE, Role.OFFICER, Role.MEMBER));
        assertEquals("recruit", ClanPermissions.promoteDeny(Role.LEADER, Role.MEMBER, true));
        assertEquals(Role.DEPUTY, ClanPermissions.promotesTo(Role.OFFICER));
        assertNull(ClanPermissions.promotesTo(Role.DEPUTY));
    }

    @Test
    void demoteOnlyJuniors() {
        assertNull(ClanPermissions.deny(Action.DEMOTE, Role.LEADER, Role.DEPUTY));
        assertNull(ClanPermissions.deny(Action.DEMOTE, Role.DEPUTY, Role.OFFICER));
        assertEquals("outranked", ClanPermissions.deny(Action.DEMOTE, Role.DEPUTY, Role.DEPUTY));
        assertEquals("bad_target", ClanPermissions.deny(Action.DEMOTE, Role.LEADER, Role.MEMBER));
        assertEquals("no_rights", ClanPermissions.deny(Action.DEMOTE, Role.OFFICER, Role.MEMBER));
        assertEquals(Role.OFFICER, ClanPermissions.demotesTo(Role.DEPUTY));
    }

    @Test
    void transferAndFormerLeader() {
        assertNull(ClanPermissions.transferDeny(Role.LEADER, Role.DEPUTY, false));
        assertEquals("recruit", ClanPermissions.transferDeny(Role.LEADER, Role.MEMBER, true));
        assertEquals("no_rights", ClanPermissions.transferDeny(Role.DEPUTY, Role.OFFICER, false));
        assertEquals(Role.DEPUTY, ClanPermissions.formerLeaderRole(new Capacity(0, 5, 1, 2)));
        assertEquals(Role.OFFICER, ClanPermissions.formerLeaderRole(new Capacity(0, 5, 2, 2)));
    }

    @Test
    void capacity() {
        Capacity full = new Capacity(3, 3, 1, 1);
        assertEquals("officers_full", ClanPermissions.capacityDeny(Role.OFFICER, full));
        assertEquals("deputies_full", ClanPermissions.capacityDeny(Role.DEPUTY, full));
        assertNull(ClanPermissions.capacityDeny(Role.MEMBER, full));
    }

    @Test
    void menuForLeaderOverOfficer() {
        List<MenuItem> m = ClanPermissions.menuFor(Role.LEADER, Role.OFFICER, false, false, false, ROOM);
        assertEquals(
                List.of(Action.PROMOTE, Action.DEMOTE, Action.MUTE, Action.KICK, Action.TRANSFER),
                m.stream().map(MenuItem::action).toList());
        assertTrue(m.stream().allMatch(MenuItem::enabled));
        assertEquals(Role.DEPUTY, m.get(0).newRole());
        assertEquals(Role.MEMBER, m.get(1).newRole());
    }

    @Test
    void menuShowsWhyGreyedOut() {
        List<MenuItem> deputyOverOfficer = ClanPermissions.menuFor(Role.DEPUTY, Role.OFFICER, false, false, true, ROOM);
        MenuItem promote = deputyOverOfficer.get(0);
        assertFalse(promote.enabled());
        assertEquals("need_leader", promote.reasonCode());
        assertEquals(Action.UNMUTE, deputyOverOfficer.get(2).action());
        assertTrue(deputyOverOfficer.get(2).enabled());

        MenuItem recruit = ClanPermissions.menuFor(Role.LEADER, Role.MEMBER, false, true, false, ROOM)
                .get(0);
        assertEquals("recruit", recruit.reasonCode());

        MenuItem full = ClanPermissions.menuFor(Role.LEADER, Role.MEMBER, false, false, false, new Capacity(5, 5, 0, 2))
                .get(0);
        assertEquals("officers_full", full.reasonCode());

        List<MenuItem> officerOverOfficer =
                ClanPermissions.menuFor(Role.OFFICER, Role.OFFICER, false, false, false, ROOM);
        assertTrue(officerOverOfficer.stream().noneMatch(MenuItem::enabled));
        assertTrue(officerOverOfficer.stream().noneMatch(i -> i.action() == Action.TRANSFER));
    }

    @Test
    void noMenuForSelfOrRankAndFile() {
        assertTrue(ClanPermissions.menuFor(Role.LEADER, Role.LEADER, true, false, false, ROOM)
                .isEmpty());
        assertTrue(ClanPermissions.menuFor(Role.MEMBER, Role.MEMBER, false, false, false, ROOM)
                .isEmpty());
        assertTrue(ClanPermissions.menuFor(null, Role.MEMBER, false, false, false, ROOM)
                .isEmpty());
    }

    @Test
    void recruitAndTexts() {
        long now = 10 * ClanRules.DAY_MS;
        assertTrue(ClanRules.isRecruit(now - 1000, now));
        assertFalse(ClanRules.isRecruit(now - ClanRules.DAY_MS, now));
        assertFalse(ClanRules.isRecruit(0, now));
        assertTrue(ClanRules.muteMinutesValid(60));
        assertFalse(ClanRules.muteMinutesValid(7));
        assertEquals("a b", ClanRules.normalizeMotd(" a\nb "));
        assertEquals(
                ClanRules.JOIN_MESSAGE_MAX,
                ClanRules.normalizeJoinMessage("x".repeat(200)).length());
    }

    @Test
    void deputiesByLevel() {
        SocialConfig c = SocialConfig.defaults();
        assertEquals(1, ClanLevels.deputies(1, c));
        assertEquals(1, ClanLevels.deputies(5, c));
        assertEquals(2, ClanLevels.deputies(6, c));
        assertEquals(1, ClanLevels.deputies(9, c.with(SocialConfig.CLAN_MAX_DEPUTIES, 1)));
        assertEquals(0, ClanLevels.deputies(9, c.with(SocialConfig.CLAN_MAX_DEPUTIES, 0)));
        assertEquals(
                4, ClanLevels.deputies(1, c.with(SocialConfig.CLAN_LEVELS, 0).with(SocialConfig.CLAN_MAX_DEPUTIES, 4)));
    }
}
