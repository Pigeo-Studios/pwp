package com.pwp.core.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class AccountRulesTest {

    @Test
    void никКакВMinecraft() {
        assertNull(AccountRules.nickError("Ivan_Medic"));
        assertNull(AccountRules.nickError("abc"));
        assertNull(AccountRules.nickError("a234567890123456"));
        assertEquals("nick_length", AccountRules.nickError("ab"));
        assertEquals("nick_length", AccountRules.nickError("a2345678901234567"));
        assertEquals("nick_chars", AccountRules.nickError("Иван"));
        assertEquals("nick_chars", AccountRules.nickError("ivan medic"));
        assertEquals("nick_required", AccountRules.nickError(null));
    }

    @Test
    void парольОт8ИНеНик() {
        assertNull(AccountRules.passwordError("korova123", "Ivan"));
        assertEquals("password_short", AccountRules.passwordError("1234567", "Ivan"));
        assertEquals("password_is_nick", AccountRules.passwordError("ivan_medic", "Ivan_Medic"));
        assertEquals("password_required", AccountRules.passwordError("", "Ivan"));
        assertEquals("password_short", AccountRules.passwordError("        ", "Ivan"));
        assertTrue(AccountRules.passwordError("x".repeat(65), "Ivan").equals("password_long"));
    }

    @Test
    void регистрацияИНовыйПарольТолькоСервер() {
        assertTrue(AccessPolicy.serverOnly("POST", "/api/v1/auth/register"));
        assertTrue(AccessPolicy.serverOnly("POST", "/api/v1/auth/tg/set-password"));
        assertTrue(AccessPolicy.serverOnly("POST", "/api/v1/auth/unlink-telegram"));
        assertTrue(AccessPolicy.serverOnly("POST", "/api/v1/auth/confirm-ip"));
        assertTrue(!AccessPolicy.serverOnly("POST", "/api/v1/auth/login"));
    }
}
