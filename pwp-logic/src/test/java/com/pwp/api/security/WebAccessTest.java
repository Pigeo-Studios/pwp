package com.pwp.api.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class WebAccessTest {
    @Test
    void sessionSlidesButNotOnEveryRequest() {
        assertFalse(WebAccess.shouldTouch(1000, 1000 + WebAccess.TOUCH_MS - 1));
        assertTrue(WebAccess.shouldTouch(1000, 1000 + WebAccess.TOUCH_MS));
        assertEquals(5000 + WebAccess.SESSION_MS, WebAccess.expiresAt(5000));
    }

    @Test
    void recoveryCodeFormatAndTolerantInput() {
        int[] idx = new int[WebAccess.RECOVERY_LEN];
        for (int i = 0; i < idx.length; i++) idx[i] = i;
        String code = WebAccess.formatRecovery(idx);
        assertEquals("ABCD-EFGH-JKMN-PQRS", code);
        assertEquals("ABCDEFGHJKMNPQRS", WebAccess.normalizeRecovery(code));
        assertEquals("ABCDEFGHJKMNPQRS", WebAccess.normalizeRecovery(" abcd efgh-jkmn pqrs "));
        assertNull(WebAccess.normalizeRecovery("ABCD-EFGH-JKMN-PQR")); // короче
        assertNull(WebAccess.normalizeRecovery("ABCD-EFGH-JKMN-PQR0")); // ноль — не из алфавита
        assertNull(WebAccess.normalizeRecovery(null));
    }
}
