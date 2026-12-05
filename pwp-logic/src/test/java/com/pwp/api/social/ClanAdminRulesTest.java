package com.pwp.api.social;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.pwp.api.social.ClanAdminRules.Level;
import com.pwp.api.social.ClanAdminRules.Op;
import com.pwp.api.social.ClanJoinPolicy.Policy;
import com.pwp.api.social.ClanRules.Role;
import org.junit.jupiter.api.Test;

class ClanAdminRulesTest {
    @Test
    void moderatorQuenchesAdminRules() {
        for (Op op : new Op[] {Op.VIEW, Op.RESET_TEXT, Op.RESET_COLOR, Op.DECIDE_RENAME, Op.KICK, Op.MUTE, Op.FREEZE}) {
            assertEquals(Level.MODERATOR, ClanAdminRules.required(op), op.name());
        }
        for (Op op : new Op[] {Op.FORCE_RENAME, Op.SET_ROLE, Op.SET_LEADER, Op.DISBAND}) {
            assertEquals(Level.ADMIN, ClanAdminRules.required(op), op.name());
            assertEquals("no_permission", ClanAdminRules.deny(Level.MODERATOR, op, Role.MEMBER, "spam"));
        }
        assertEquals(Level.OWNER, ClanAdminRules.required(Op.RESTORE));
        assertEquals("no_permission", ClanAdminRules.deny(Level.ADMIN, Op.RESTORE, null, "back"));
        assertEquals("no_permission", ClanAdminRules.deny(null, Op.VIEW, null, null));
    }

    @Test
    void reasonAndTargets() {
        assertNull(ClanAdminRules.deny(Level.MODERATOR, Op.VIEW, null, null));
        assertNull(ClanAdminRules.deny(Level.MODERATOR, Op.DECIDE_RENAME, null, ""));
        assertEquals("reason_required", ClanAdminRules.deny(Level.MODERATOR, Op.FREEZE, null, " ab "));
        assertEquals("target_leader", ClanAdminRules.deny(Level.OWNER, Op.KICK, Role.LEADER, "abuse"));
        assertNull(ClanAdminRules.deny(Level.MODERATOR, Op.KICK, Role.DEPUTY, "abuse"));
        assertEquals("bad_target", ClanAdminRules.deny(Level.ADMIN, Op.SET_LEADER, Role.LEADER, "swap"));
        assertNull(ClanAdminRules.deny(Level.ADMIN, Op.DISBAND, null, "dead clan"));
        assertEquals("target_leader", ClanAdminRules.roleDeny(Role.LEADER, Role.OFFICER));
        assertEquals("bad_target", ClanAdminRules.roleDeny(Role.OFFICER, Role.OFFICER));
        assertNull(ClanAdminRules.roleDeny(Role.MEMBER, Role.DEPUTY));
        assertEquals(Op.RESET_TEXT, Op.of("reset_text"));
        assertEquals(
                ClanAdminRules.REASON_MAX,
                ClanAdminRules.clipReason("z".repeat(99)).length());
    }

    @Test
    void joinPolicy() {
        assertEquals(Policy.REQUEST, ClanJoinPolicy.of(-1, true));
        assertEquals(Policy.CLOSED, ClanJoinPolicy.of(-1, false));
        assertEquals(Policy.OPEN, ClanJoinPolicy.of(2, false));
        assertEquals(Policy.CLOSED, ClanJoinPolicy.of(9, false));
        assertEquals("closed", ClanJoinPolicy.joinDeny(Policy.CLOSED, false, 50, 1, false));
        assertNull(ClanJoinPolicy.joinDeny(Policy.CLOSED, false, 1, 9, true));
        assertEquals("not_open", ClanJoinPolicy.joinDeny(Policy.REQUEST, true, 50, 1, false));
        assertEquals("low_level_join", ClanJoinPolicy.joinDeny(Policy.OPEN, true, 4, 5, false));
        assertNull(ClanJoinPolicy.joinDeny(Policy.OPEN, true, 5, 5, false));
        assertNull(ClanJoinPolicy.joinDeny(Policy.REQUEST, false, 1, 0, false));
        assertEquals(ClanRules.MIN_JOIN_LEVEL_MAX, ClanJoinPolicy.clampMinLevel(999));
    }
}
