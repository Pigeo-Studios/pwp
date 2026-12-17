package com.pwp.core.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

/** {@code /launcher/ban} от имени персонала: только младшего по роли (модератор не банит офлайн-админа). */
class LauncherBanRankTest {
    static final String DENY = "target rank is not lower than yours";

    @Test
    void staffBansOnlyLowerRank() {
        assertNull(LauncherController.banRankDenial(true, "moderator", "user"));
        assertNull(LauncherController.banRankDenial(true, "moderator", null));
        assertNull(LauncherController.banRankDenial(true, "admin", "moderator"));
        assertEquals(DENY, LauncherController.banRankDenial(true, "moderator", "admin"));
        assertEquals(DENY, LauncherController.banRankDenial(true, "moderator", "owner"));
        assertEquals(DENY, LauncherController.banRankDenial(true, "moderator", "moderator"));
        assertEquals(DENY, LauncherController.banRankDenial(true, "admin", "owner"));
        // владелец — потолок лестницы (AccessLevel.outranks)
        assertNull(LauncherController.banRankDenial(true, "owner", "admin"));
    }

    @Test
    void unknownOrNonStaffActorIsDenied() {
        assertEquals("admin not found", LauncherController.banRankDenial(false, null, "user"));
        assertEquals("not staff", LauncherController.banRankDenial(true, "user", "user"));
    }
}
