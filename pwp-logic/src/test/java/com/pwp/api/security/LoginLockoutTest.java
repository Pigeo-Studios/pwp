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

    /** Проверка безопасности 13.12, п. 1: чужой ошибается с многих адресов — хозяин с доверенного адреса входит. */
    @Test
    void strangerFailsOwnerStillGetsIn() {
        LoginLockout.State account = LoginLockout.State.NONE;
        // чужой: 10 адресов, с каждого — пока пускает пара «аккаунт + адрес»
        for (int ip = 0; ip < 10; ip++) {
            LoginLockout.State pair = LoginLockout.State.NONE;
            for (int i = 0; i < 50; i++) {
                LoginLockout.Attempt a = LoginLockout.begin(pair, account, false, T);
                if (!a.allowed()) break;
                pair = a.pair();
                account = a.account();
            }
            assertTrue(LoginLockout.waitMs(pair, account, false, T) > 0, "адрес чужого упёрся в паузу");
        }
        assertEquals(LoginLockout.ACCOUNT_FREE_FAILS, account.fails()); // дальше новые адреса ждут
        // хозяин с доверенного адреса: пара чистая, мягкая пауза аккаунта его не держит
        assertEquals(0, LoginLockout.waitMs(LoginLockout.State.NONE, account, true, T));
        // с нового адреса мягкая пауза есть, но короткая — не «навсегда»
        long soft = LoginLockout.waitMs(LoginLockout.State.NONE, account, false, T);
        assertTrue(soft > 0 && soft <= LoginLockout.ACCOUNT_MAX_PAUSE_MS, String.valueOf(soft));
    }

    /** П. 4: попытка засчитана до проверки — пачка запросов не проходит мимо паузы; верный пароль снимает свою. */
    @Test
    void attemptIsCountedBeforeCheckAndUndoneOnSuccess() {
        LoginLockout.State pair = LoginLockout.State.NONE, account = LoginLockout.State.NONE;
        int passed = 0;
        for (int i = 0; i < 100; i++) { // сто одновременных: каждая видит счёт предыдущей
            LoginLockout.Attempt a = LoginLockout.begin(pair, account, false, T);
            if (!a.allowed()) continue;
            passed++;
            pair = a.pair();
            account = a.account();
        }
        assertEquals(LoginLockout.FREE_FAILS, passed);
        LoginLockout.State one =
                LoginLockout.begin(LoginLockout.State.NONE, null, false, T).pair();
        assertEquals(LoginLockout.State.NONE, LoginLockout.undo(one));
        assertEquals(2, LoginLockout.undo(new LoginLockout.State(3, T)).fails());
    }

    @Test
    void ipv6CountsByNetwork() {
        assertEquals("1.2.3.4", LoginLockout.ipGroup("1.2.3.4"));
        assertEquals("2001:db8:1:2::/64", LoginLockout.ipGroup("2001:db8:1:2:aaaa:bbbb:cccc:dddd"));
        assertEquals("2001:db8:1:2::/64", LoginLockout.ipGroup("2001:0db8:0001:0002::1"));
        assertEquals("2001:db8:1:2::/64", LoginLockout.ipGroup("[2001:db8:1:2::ffff]"));
        assertEquals("2001:db8:0:0::/64", LoginLockout.ipGroup("2001:db8::1"));
        assertEquals("1.2.3.4", LoginLockout.ipGroup("::ffff:1.2.3.4"));
        assertEquals("0:0:0:0::/64", LoginLockout.ipGroup("::1"));
        assertEquals("not-an-ip", LoginLockout.ipGroup("not-an-ip"));
        assertEquals("", LoginLockout.ipGroup(null));
    }
}
