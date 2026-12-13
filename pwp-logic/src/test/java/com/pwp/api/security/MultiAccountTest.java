package com.pwp.api.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pwp.api.security.MultiAccount.Signals;
import com.pwp.api.security.MultiAccount.Verdict;
import com.pwp.api.security.MultiAccount.Where;
import org.junit.jupiter.api.Test;

class MultiAccountTest {
    private static final int LIMIT = AccountLimits.DEFAULT_PER_DEVICE;

    private static MultiAccount.Decision at(Where w, Signals s) {
        return MultiAccount.decide(s, w, LIMIT);
    }

    @Test
    void defaultIsOneAccountPerDevice() {
        assertEquals(1, AccountLimits.DEFAULT_PER_DEVICE);
    }

    @Test
    void sameDeviceIsRefusedAtRegistrationAndGameLogin() {
        Signals s = new Signals(1, false, false, 0, false, false);
        for (Where w : new Where[] {Where.REGISTER, Where.GAME_LOGIN}) {
            MultiAccount.Decision d = at(w, s);
            assertEquals(Verdict.DENY, d.verdict());
            assertEquals(MultiAccount.DEVICE, d.reason());
            assertFalse(d.report(), "просто второй аккаунт — не обращение");
        }
        // на сервере — только пометка
        assertEquals(Verdict.FLAG, at(Where.SERVER_JOIN, s).verdict());
    }

    @Test
    void exemptionAndOldPairsPassWithFlag() {
        assertEquals(
                Verdict.FLAG,
                at(Where.GAME_LOGIN, new Signals(1, false, true, 0, false, false))
                        .verdict());
        assertEquals(
                Verdict.FLAG,
                at(Where.GAME_LOGIN, new Signals(1, true, false, 0, false, false))
                        .verdict());
        assertTrue(at(Where.GAME_LOGIN, new Signals(1, false, true, 0, false, false))
                .note()
                .contains("исключение"));
    }

    @Test
    void sharedAddressOnlyFlags() {
        MultiAccount.Decision d = at(Where.REGISTER, new Signals(0, false, false, 5, false, false));
        assertEquals(Verdict.FLAG, d.verdict());
        assertNull(d.reason());
        assertFalse(d.report());
    }

    @Test
    void bannedLinkRefusesAndReportsEvenWithExemption() {
        MultiAccount.Decision d = at(Where.GAME_LOGIN, new Signals(1, true, true, 0, true, false));
        assertEquals(Verdict.DENY, d.verdict());
        assertEquals(MultiAccount.BANNED_LINK, d.reason());
        assertTrue(d.report());
        assertEquals(
                Verdict.DENY,
                at(Where.REGISTER, new Signals(0, false, false, 0, true, false)).verdict());
        // забаненный только по общему адресу — обращение без отказа
        MultiAccount.Decision ip = at(Where.REGISTER, new Signals(0, false, false, 1, false, true));
        assertEquals(Verdict.FLAG, ip.verdict());
        assertTrue(ip.report());
        // на сервере бан-связь — пометка с обращением, без отказа
        MultiAccount.Decision srv = at(Where.SERVER_JOIN, new Signals(0, false, false, 0, true, false));
        assertEquals(Verdict.FLAG, srv.verdict());
        assertTrue(srv.report());
    }

    @Test
    void cleanAccountPassesAndLimitZeroMeansNoLimit() {
        assertEquals(
                Verdict.ALLOW,
                at(Where.GAME_LOGIN, new Signals(0, false, false, 0, false, false))
                        .verdict());
        assertEquals(
                Verdict.FLAG,
                MultiAccount.decide(new Signals(3, false, false, 0, false, false), Where.REGISTER, 0)
                        .verdict());
        assertEquals(
                Verdict.FLAG,
                MultiAccount.decide(new Signals(1, false, false, 0, false, false), Where.REGISTER, 2)
                        .verdict());
    }

    @Test
    void trustRule() {
        assertNull(AccountTrust.deny(true, AccountTrust.Feature.CREATE_CLAN));
        for (AccountTrust.Feature f : AccountTrust.Feature.values()) {
            assertEquals(AccountTrust.NOT_VERIFIED, AccountTrust.deny(false, f), f.name());
        }
        assertEquals(AccountTrust.Level.VERIFIED, AccountTrust.of(true));
    }
}
