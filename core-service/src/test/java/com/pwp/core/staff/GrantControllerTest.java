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
        assertEquals(StaffPerm.GRANT_DONOR, GrantController.permFor("donor"));
        assertThrows(BadRequestResponse.class, () -> GrantController.permFor("role"));
        // донат-тир по умолчанию — только владелец
        assertTrue(StaffPermTable.defaults().minRole(StaffPerm.GRANT_DONOR) == AccessLevel.OWNER);
    }

    @Test
    void grantIsIdempotentAndCreateNeedsCatalogEdit() {
        assertTrue(Idempotency.PATHS.contains("/api/v1/admin/grant"));
        assertEquals(StaffPerm.CATALOG_EDIT, StaffRoutes.of("POST", "/api/v1/admin/grant/item").perm());
        assertEquals(StaffPerm.GRANT_COSMETIC, StaffRoutes.of("GET", "/api/v1/admin/grant/catalog").perm());
    }
}
