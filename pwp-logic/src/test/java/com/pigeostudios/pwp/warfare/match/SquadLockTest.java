package com.pigeostudios.pwp.warfare.match;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class SquadLockTest {

    @Test
    void lockNeedsThreeMembers() {
        assertEquals(SquadLock.DENY_TOO_SMALL, SquadLock.lockDenyReason(false, 1, false));
        assertEquals(SquadLock.DENY_TOO_SMALL, SquadLock.lockDenyReason(false, 2, false));
        assertNull(SquadLock.lockDenyReason(false, 3, false));
        assertNull(SquadLock.lockDenyReason(false, 9, false));
    }

    @Test
    void unlockAlwaysAllowed() {
        assertNull(SquadLock.lockDenyReason(true, 1, false));
    }

    @Test
    void crewSquadsMayLockSmall() {
        assertNull(SquadLock.lockDenyReason(false, 1, true));
        assertFalse(SquadLock.autoUnlock(true, 1, true));
    }

    @Test
    void crewIsLeaderOnlyButNotOfficer() {
        assertTrue(SquadLock.crew("Mechanic Officer", true));
        assertTrue(SquadLock.crew("Pilot Officer", true));
        assertFalse(SquadLock.crew(KitLimits.OFFICER, true), "обычный лидер пехоты");
        assertFalse(SquadLock.crew("Rifleman", false));
        assertFalse(SquadLock.crew(null, true));
        assertFalse(SquadLock.crew("", true));
    }

    @Test
    void shrunkSquadOpensItself() {
        assertTrue(SquadLock.autoUnlock(true, 2, false));
        assertFalse(SquadLock.autoUnlock(true, 3, false));
        assertFalse(SquadLock.autoUnlock(false, 1, false), "открытый — нечего открывать");
    }

    @Test
    void crewRolesAreLeaderOnlyInSquadRules() {
        // исключение держится на таблице лимитов: роли командиров экипажа и пилотов — «только лидер»
        assertTrue(KitLimits.SQUAD_RULES.get("Mechanic Officer").leaderOnly());
        assertTrue(KitLimits.SQUAD_RULES.get("Pilot Officer").leaderOnly());
    }
}
