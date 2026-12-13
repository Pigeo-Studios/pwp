package com.pwp.api.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class LoginLockoutTest {
    private static final long T = 1_000_000_000L;

    @Test
    void typosAreFreeThenPauseGrows() {
        LoginLockout.State s = LoginLockout.State.NONE;
        for (int i = 0; i < LoginLockout.FREE_FAILS - 1; i++) {
            s = LoginLockout.fail(s, T);
            assertEquals(0, LoginLockout.waitMs(s, T));
        }
        s = LoginLockout.fail(s, T); // пятая подряд
        assertEquals(LoginLockout.FIRST_PAUSE_MS, LoginLockout.waitMs(s, T));
        assertEquals(10_000, LoginLockout.waitMs(s, T + 20_000));
        assertEquals(0, LoginLockout.waitMs(s, T + LoginLockout.FIRST_PAUSE_MS));
        s = LoginLockout.fail(s, T + 40_000); // шестая — пауза вдвое
        assertEquals(2 * LoginLockout.FIRST_PAUSE_MS, LoginLockout.waitMs(s, T + 40_000));
    }

    @Test
    void pauseIsCappedAndForgotten() {
        assertEquals(LoginLockout.MAX_PAUSE_MS, LoginLockout.pauseMs(100));
        assertTrue(LoginLockout.pauseMs(LoginLockout.FREE_FAILS + 4) <= LoginLockout.MAX_PAUSE_MS);
        LoginLockout.State s = new LoginLockout.State(50, T);
        assertEquals(0, LoginLockout.waitMs(s, T + LoginLockout.FORGET_MS));
        assertEquals(1, LoginLockout.fail(s, T + LoginLockout.FORGET_MS).fails());
        assertEquals(1, LoginLockout.waitSeconds(1));
        assertEquals(30, LoginLockout.waitSeconds(29_001));
    }
}
