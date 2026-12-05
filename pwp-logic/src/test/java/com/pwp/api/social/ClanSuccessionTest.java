package com.pwp.api.social;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pwp.api.social.ClanRules.Role;
import com.pwp.api.social.ClanSuccession.Candidate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class ClanSuccessionTest {
    private static final long DAY = ClanRules.DAY_MS;
    private static final long NOW = 400 * DAY;

    @Test
    void leaderIdleAfterThreshold() {
        assertFalse(ClanSuccession.leaderIdle(NOW - 29 * DAY, NOW, 30));
        assertTrue(ClanSuccession.leaderIdle(NOW - 30 * DAY, NOW, 30));
        assertFalse(ClanSuccession.leaderIdle(NOW - 300 * DAY, NOW, 0));
        assertFalse(ClanSuccession.leaderIdle(0, NOW, 30));
    }

    @Test
    void warnsOnceSevenDaysBefore() {
        long seen = NOW - 24 * DAY;
        assertTrue(ClanSuccession.shouldWarn(seen, 0, NOW, 30));
        assertFalse(ClanSuccession.shouldWarn(seen, NOW - DAY, NOW, 30));
        assertFalse(ClanSuccession.shouldWarn(NOW - 22 * DAY, 0, NOW, 30));
        assertFalse(ClanSuccession.shouldWarn(NOW - 31 * DAY, 0, NOW, 30));
        assertFalse(ClanSuccession.shouldWarn(seen, 0, NOW, 0));
        assertEquals(seen + 23 * DAY, ClanSuccession.warnAt(seen, 30));
    }

    @Test
    void picksSeniorActiveThenEarliest() {
        List<Candidate> m = List.of(
                new Candidate("leader", Role.LEADER, 1, NOW - 40 * DAY),
                new Candidate("off-old", Role.OFFICER, 10, NOW - DAY),
                new Candidate("dep-idle", Role.DEPUTY, 5, NOW - 20 * DAY),
                new Candidate("off-new", Role.OFFICER, 20, NOW - DAY),
                new Candidate("member", Role.MEMBER, 2, NOW));
        assertEquals(Optional.of("off-old"), ClanSuccession.pick(m, NOW, 14));
        assertEquals(Optional.of("dep-idle"), ClanSuccession.pick(m, NOW, 30));
    }

    @Test
    void sleepingClanGetsNobody() {
        List<Candidate> m = List.of(
                new Candidate("leader", Role.LEADER, 1, NOW - 40 * DAY),
                new Candidate("gone", Role.DEPUTY, 2, NOW - 40 * DAY),
                new Candidate("never", Role.OFFICER, 3, 0));
        assertEquals(Optional.empty(), ClanSuccession.pick(m, NOW, 14));
    }

    @Test
    void tieBreaksByUuid() {
        List<Candidate> m = List.of(new Candidate("b", Role.OFFICER, 7, NOW), new Candidate("a", Role.OFFICER, 7, NOW));
        assertEquals(Optional.of("a"), ClanSuccession.pick(m, NOW, 14));
    }
}
