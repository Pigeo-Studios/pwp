package com.pwp.api.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class RegistrationPowTest {
    private static final byte[] KEY = "0123456789abcdef0123456789abcdef".getBytes();
    private static final byte[] SALT = {1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16};
    private static final long T = 1_700_000_000_000L;

    @Test
    void solvedChallengePasses() {
        RegistrationPow.Challenge c = RegistrationPow.issue(KEY, T, 12, SALT);
        String nonce = RegistrationPow.solve(c.salt(), c.bits());
        assertNull(RegistrationPow.check(KEY, c.token(), nonce, T + 5_000, 12));
        assertTrue(RegistrationPow.leadingZeroBits(RegistrationPow.sha256(c.salt() + ":" + nonce)) >= 12);
    }

    @Test
    void wrongNonceOrNoChallengeIsRefused() {
        RegistrationPow.Challenge c = RegistrationPow.issue(KEY, T, 16, SALT);
        String nonce = RegistrationPow.solve(c.salt(), 16);
        String wrong = Long.toString(Long.parseLong(nonce) + 1);
        // соседнее число почти наверняка не решение (вероятность 1/65536)
        assertEquals(RegistrationPow.UNSOLVED, RegistrationPow.check(KEY, c.token(), wrong, T, 16));
        assertEquals(RegistrationPow.UNSOLVED, RegistrationPow.check(KEY, c.token(), "-1", T, 16));
        assertEquals(RegistrationPow.UNSOLVED, RegistrationPow.check(KEY, c.token(), "", T, 16));
        assertEquals(RegistrationPow.REQUIRED, RegistrationPow.check(KEY, "", nonce, T, 16));
        assertEquals(RegistrationPow.REQUIRED, RegistrationPow.check(KEY, null, nonce, T, 16));
    }

    @Test
    void forgedOrLoweredChallengeIsInvalid() {
        RegistrationPow.Challenge c = RegistrationPow.issue(KEY, T, 16, SALT);
        // бот снижает сложность в задаче — подпись не сходится
        String easier = c.token().replaceFirst("\\.16\\.", ".1.");
        assertEquals(RegistrationPow.INVALID, RegistrationPow.check(KEY, easier, "0", T, 0));
        // чужой ключ
        assertEquals(
                RegistrationPow.INVALID,
                RegistrationPow.check("other-key-other-key-other-key-00".getBytes(), c.token(), "0", T, 0));
        assertEquals(RegistrationPow.INVALID, RegistrationPow.check(KEY, "a.b.c", "0", T, 0));
        // задача выдана до того, как владелец поднял сложность
        RegistrationPow.Challenge old = RegistrationPow.issue(KEY, T, 8, SALT);
        String n = RegistrationPow.solve(old.salt(), 8);
        assertEquals(RegistrationPow.INVALID, RegistrationPow.check(KEY, old.token(), n, T, 16));
    }

    @Test
    void challengeExpires() {
        RegistrationPow.Challenge c = RegistrationPow.issue(KEY, T, 4, SALT);
        String n = RegistrationPow.solve(c.salt(), 4);
        assertNull(RegistrationPow.check(KEY, c.token(), n, T + RegistrationPow.TTL_MS, 4));
        assertEquals(
                RegistrationPow.EXPIRED, RegistrationPow.check(KEY, c.token(), n, T + RegistrationPow.TTL_MS + 1, 4));
        assertEquals(RegistrationPow.INVALID, RegistrationPow.check(KEY, c.token(), n, T - 120_000, 4));
    }

    @Test
    void bitsAreClamped() {
        assertEquals(
                RegistrationPow.MAX_BITS,
                RegistrationPow.issue(KEY, T, 99, SALT).bits());
        assertEquals(0, RegistrationPow.issue(KEY, T, -3, SALT).bits());
    }

    @Test
    void leadingZeroBitsCounts() {
        assertEquals(0, RegistrationPow.leadingZeroBits(new byte[] {(byte) 0x80}));
        assertEquals(7, RegistrationPow.leadingZeroBits(new byte[] {1}));
        assertEquals(12, RegistrationPow.leadingZeroBits(new byte[] {0, 0x0F}));
        assertEquals(16, RegistrationPow.leadingZeroBits(new byte[] {0, 0}));
    }

    @Test
    void spentOnceAndBounded() {
        RegistrationPow.Spent s = new RegistrationPow.Spent(3);
        assertTrue(s.spend("a", T));
        assertFalse(s.spend("a", T + 1));
        assertTrue(s.spend("b", T));
        assertTrue(s.spend("c", T));
        assertTrue(s.spend("d", T)); // вытеснена самая старая «a»
        assertEquals(3, s.size());
        // срок прошёл — память освобождается
        assertTrue(s.spend("e", T + RegistrationPow.TTL_MS + 120_000));
        assertEquals(1, s.size());
    }
}
