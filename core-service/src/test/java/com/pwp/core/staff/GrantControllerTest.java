package com.pwp.core.staff;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pwp.api.security.AccessLevel;
import com.pwp.api.security.StaffPerm;
import com.pwp.api.security.StaffPermTable;
import com.pwp.core.api.Idempotency;
import io.javalin.http.BadRequestResponse;
import org.junit.jupiter.api.Test;

class GrantControllerTest {
    @Test
    void permissionByKind() {
        assertEquals(StaffPerm.GRANT_COSMETIC, GrantController.permFor("cosmetic"));
        assertEquals(StaffPerm.GRANT_CURRENCY, GrantController.permFor("coins"));
        assertEquals(StaffPerm.GRANT_CURRENCY, GrantController.permFor("xp"));
        assertEquals(StaffPerm.GRANT_SUPPORT, GrantController.permFor("support"));
        assertThrows(BadRequestResponse.class, () -> GrantController.permFor("role"));
        assertThrows(BadRequestResponse.class, () -> GrantController.permFor("donor"));
        // «Поддержка PWP» — деньги: по умолчанию только владелец
        assertTrue(StaffPermTable.defaults().minRole(StaffPerm.GRANT_SUPPORT) == AccessLevel.OWNER);
    }

    @Test
    void supportMonthsBounded() {
        com.google.gson.JsonObject b = new com.google.gson.JsonObject();
        b.addProperty("amount", 3);
        assertEquals(3, GrantController.months(b));
        b.addProperty("amount", 13);
        assertEquals(0, GrantController.months(b));
        b.addProperty("amount", -1);
        assertEquals(0, GrantController.months(b));
        b.addProperty("amount", "x");
        assertEquals(0, GrantController.months(b));
        // маршруты поддержки — по праву grant.support
        assertEquals(StaffPerm.GRANT_SUPPORT, StaffRoutes.of("GET", "/api/v1/admin/support").perm());
        assertEquals(StaffPerm.GRANT_SUPPORT, StaffRoutes.of("POST", "/api/v1/admin/support/goal").perm());
    }

    @Test
    void grantIsIdempotentAndCreateNeedsCatalogEdit() {
        assertTrue(Idempotency.PATHS.contains("/api/v1/admin/grant"));
        assertEquals(StaffPerm.CATALOG_EDIT, StaffRoutes.of("POST", "/api/v1/admin/grant/item").perm());
        assertEquals(StaffPerm.GRANT_COSMETIC, StaffRoutes.of("GET", "/api/v1/admin/grant/catalog").perm());
    }
}
