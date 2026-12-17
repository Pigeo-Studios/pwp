package com.pwp.core.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

/** {@code /launcher/ban} от имени персонала: только младшего по роли (модератор не банит офлайн-админа). */
class LauncherBanRankTest {
    static final String DENY = "target rank is not lower than yours";

    @Test
    void staffBansOnlyLowerRank() {
        assertNull(LauncherController.banRankDenial(true, "moderator", null, "user"));
        assertNull(LauncherController.banRankDenial(true, "moderator", null, null));
        assertNull(LauncherController.banRankDenial(true, "admin", null, "moderator"));
        assertEquals(DENY, LauncherController.banRankDenial(true, "moderator", null, "admin"));
        assertEquals(DENY, LauncherController.banRankDenial(true, "moderator", null, "owner"));
        assertEquals(DENY, LauncherController.banRankDenial(true, "moderator", null, "moderator"));
        assertEquals(DENY, LauncherController.banRankDenial(true, "admin", null, "owner"));
        // владелец — потолок лестницы (AccessLevel.outranks)
        assertNull(LauncherController.banRankDenial(true, "owner", null, "admin"));
    }

    @Test
    void unknownOrNonStaffActorIsDenied() {
        assertEquals("admin not found", LauncherController.banRankDenial(false, null, null, "user"));
        assertEquals("not staff", LauncherController.banRankDenial(true, "user", null, "user"));
    }

    @Test
    void serverLevelRaisesActorOnlyWhenGiven() {
        // op-админ без роли в БД: мод передаёт свой уровень (по ключу API) — бан модератора проходит
        assertNull(LauncherController.banRankDenial(true, "user", "ADMIN", "moderator"));
        assertNull(LauncherController.banRankDenial(false, null, "ADMIN", "user"));
        // max: заявленный ниже роли в БД роль не понижает
        assertNull(LauncherController.banRankDenial(true, "admin", "PLAYER", "moderator"));
        // без заявленного (сессия/не сервер) — только роль в БД
        assertEquals("not staff", LauncherController.banRankDenial(true, "user", null, "user"));
        assertEquals(DENY, LauncherController.banRankDenial(true, "user", "ADMIN", "owner"));
        assertEquals("not staff", LauncherController.banRankDenial(true, "user", "garbage", "user"));
    }
}
