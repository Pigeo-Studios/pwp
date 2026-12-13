package com.pwp.api.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pwp.api.security.AccountLimits.Limits;
import org.junit.jupiter.api.Test;

class AccountLimitsTest {
    @Test
    void registrationLimitsByIpAndDevice() {
        Limits l = new Limits(3, 10, 3);
        assertNull(AccountLimits.registerDeny(2, 9, 2, l));
        assertEquals(AccountLimits.IP_HOUR, AccountLimits.registerDeny(3, 3, 0, l));
        assertEquals(AccountLimits.IP_DAY, AccountLimits.registerDeny(0, 10, 0, l));
        assertEquals(AccountLimits.DEVICE, AccountLimits.registerDeny(0, 0, 3, l));
        // 0 — без лимита
        assertNull(AccountLimits.registerDeny(100, 100, 100, new Limits(0, 0, 0)));
    }

    @Test
    void deviceLetsKnownAccountsInAndStopsNewOnes() {
        assertTrue(AccountLimits.deviceAllows(2, false, 3));
        assertFalse(AccountLimits.deviceAllows(3, false, 3));
        assertTrue(AccountLimits.deviceAllows(5, true, 3)); // свой аккаунт с этого устройства — всегда
        assertTrue(AccountLimits.deviceAllows(9, false, 0));
    }
}
