package com.pwp.api.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.pwp.api.security.TargetRankRules.Verdict;
import org.junit.jupiter.api.Test;

class TargetRankRulesTest {
    @Test
    void knownRoles() {
        assertEquals(AccessLevel.PLAYER, TargetRankRules.knownRole(null));
        assertEquals(AccessLevel.PLAYER, TargetRankRules.knownRole(""));
        assertEquals(AccessLevel.PLAYER, TargetRankRules.knownRole("user"));
        assertEquals(AccessLevel.MODERATOR, TargetRankRules.knownRole("Support"));
        assertEquals(AccessLevel.OWNER, TargetRankRules.knownRole(" owner "));
        assertNull(TargetRankRules.knownRole("superadmin"));
    }

    @Test
    void moderatorCannotPunishOfflineOwnerOrAdmin() {
        assertEquals(Verdict.RANK, TargetRankRules.offline(AccessLevel.MODERATOR, 0, true, true, "owner"));
        assertEquals(Verdict.RANK, TargetRankRules.offline(AccessLevel.MODERATOR, 0, true, true, "admin"));
        assertEquals(Verdict.RANK, TargetRankRules.offline(AccessLevel.MODERATOR, 0, true, true, "moderator"));
        // op сервера без роли в базе — тоже старший
        assertEquals(Verdict.RANK, TargetRankRules.offline(AccessLevel.MODERATOR, 4, true, false, null));
        assertEquals(Verdict.RANK, TargetRankRules.offline(AccessLevel.ADMIN, 2, false, false, null));
    }

    @Test
    void juniorTargetAllowed() {
        assertEquals(Verdict.ALLOW, TargetRankRules.offline(AccessLevel.MODERATOR, 0, true, true, "user"));
        assertEquals(Verdict.ALLOW, TargetRankRules.offline(AccessLevel.MODERATOR, 0, true, true, "helper"));
        assertEquals(Verdict.ALLOW, TargetRankRules.offline(AccessLevel.HELPER, 0, true, false, null));
        assertEquals(Verdict.ALLOW, TargetRankRules.offline(AccessLevel.ADMIN, 0, true, true, "moderator"));
    }

    @Test
    void failClosed() {
        // core лёг — роль не узнать
        assertEquals(Verdict.UNKNOWN, TargetRankRules.offline(AccessLevel.ADMIN, 0, false, false, null));
        // незнакомая роль — отказ
        assertEquals(Verdict.RANK, TargetRankRules.offline(AccessLevel.ADMIN, 0, true, true, "superadmin"));
    }

    @Test
    void ownerAlwaysAllowed() {
        assertEquals(Verdict.ALLOW, TargetRankRules.offline(AccessLevel.OWNER, 4, false, false, null));
        assertEquals(Verdict.ALLOW, TargetRankRules.offline(AccessLevel.OWNER, 0, true, true, "owner"));
    }
}
