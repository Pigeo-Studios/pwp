package com.pwp.core.staff;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pwp.api.security.AccessLevel;
import com.pwp.api.security.StaffPerm;
import com.pwp.api.security.StaffPermTable;
import java.util.Map;
import org.junit.jupiter.api.Test;

class StaffRoutesTest {
    private final StaffPermTable def = StaffPermTable.defaults();

    private boolean ok(AccessLevel role, String method, String path) {
        return StaffRoutes.of(method, path).allows(role, def);
    }

    @Test
    void helperSeesQueueAndCardsButCannotBan() {
        assertTrue(ok(AccessLevel.HELPER, "GET", "/api/v1/admin/me"));
        assertTrue(ok(AccessLevel.HELPER, "GET", "/api/v1/admin/reports"));
        assertTrue(ok(AccessLevel.HELPER, "POST", "/api/v1/admin/reports/reply"));
        assertTrue(ok(AccessLevel.HELPER, "GET", "/api/v1/admin/player/0f3c7e2a-1111-2222-3333-444455556666/card"));
        assertTrue(ok(AccessLevel.HELPER, "POST", "/api/v1/admin/player/0f3c7e2a-1111-2222-3333-444455556666/notes"));
        assertTrue(ok(AccessLevel.HELPER, "POST", "/api/v1/admin/warn"));
        assertFalse(ok(AccessLevel.HELPER, "POST", "/api/v1/admin/ban"));
        assertFalse(ok(AccessLevel.HELPER, "POST", "/api/v1/admin/reports/resolve"));
        assertFalse(ok(AccessLevel.HELPER, "GET", "/api/v1/admin/anticheat/detections"));
        assertFalse(ok(AccessLevel.PLAYER, "GET", "/api/v1/admin/me"));
    }

    @Test
    void moderatorAndAdminSplit() {
        assertTrue(ok(AccessLevel.MODERATOR, "POST", "/api/v1/admin/ban"));
        assertTrue(ok(AccessLevel.MODERATOR, "POST", "/api/v1/admin/clans/action"));
        assertTrue(ok(AccessLevel.MODERATOR, "POST", "/api/v1/admin/tournaments/5/result"));
        assertFalse(ok(AccessLevel.MODERATOR, "POST", "/api/v1/admin/tournaments/save"));
        assertFalse(ok(AccessLevel.MODERATOR, "POST", "/api/v1/admin/hwid-ban"));
        assertFalse(ok(AccessLevel.MODERATOR, "POST", "/api/v1/admin/grant"));
        assertTrue(ok(AccessLevel.ADMIN, "POST", "/api/v1/admin/grant"));
        assertTrue(ok(AccessLevel.ADMIN, "POST", "/api/v1/admin/set-role"));
        assertFalse(ok(AccessLevel.ADMIN, "POST", "/api/v1/admin/staff/permissions"));
        assertFalse(ok(AccessLevel.ADMIN, "POST", "/api/v1/admin/delete-account"));
        assertTrue(ok(AccessLevel.OWNER, "POST", "/api/v1/admin/staff/permissions"));
    }

    @Test
    void unlistedRouteNeedsAdminAsBefore() {
        StaffRoutes.Need n = StaffRoutes.of("POST", "/api/v1/admin/something-new");
        assertNull(n.perm());
        assertEquals(AccessLevel.ADMIN, n.level());
        assertFalse(n.allows(AccessLevel.MODERATOR, def));
    }

    @Test
    void overrideMovesRoute() {
        StaffPermTable t = StaffPermTable.of(Map.of(StaffPerm.PUNISH_KICK.id, "HELPER", StaffPerm.NEWS.id, "MODERATOR"));
        assertTrue(StaffRoutes.of("POST", "/api/v1/admin/news").allows(AccessLevel.MODERATOR, t));
        assertFalse(StaffRoutes.of("POST", "/api/v1/admin/news").allows(AccessLevel.MODERATOR, def));
    }
}
