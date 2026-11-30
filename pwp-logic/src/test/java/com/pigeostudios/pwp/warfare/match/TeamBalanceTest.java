package com.pigeostudios.pwp.warfare.match;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class TeamBalanceTest {
    @Test
    void smallerTeam() {
        assertEquals("Blue", TeamBalance.smaller(0, 0));
        assertEquals("Red", TeamBalance.smaller(3, 2));
        assertEquals("Blue", TeamBalance.smaller(2, 3));
    }

    @Test
    void joinLimit() {
        assertTrue(TeamBalance.canJoin("BLUE", 1, 0));
        assertFalse(TeamBalance.canJoin("blue", 2, 0));
        assertTrue(TeamBalance.canJoin("Red", 0, 1));
        assertFalse(TeamBalance.canJoin("Red", 5, 7));
    }

    @Test
    void resolveRequest() {
        assertEquals("Blue", TeamBalance.resolve("BLUE", 9, 0));
        assertEquals("Red", TeamBalance.resolve("red", 0, 9));
        assertEquals("Red", TeamBalance.resolve("AUTO", 4, 3));
        assertNull(TeamBalance.resolve("green", 0, 0));
        assertNull(TeamBalance.resolve(null, 0, 0));
    }

    @Test
    void autoAlwaysJoinable() {
        for (int b = 0; b < 6; b++) {
            for (int r = 0; r < 6; r++) {
                assertTrue(TeamBalance.canJoin(TeamBalance.resolve("AUTO", b, r), b, r));
            }
        }
    }

    @Test
    void joinWithoutTeamAnyTime() {
        assertEquals(TeamBalance.Verdict.OK, TeamBalance.check("", "Blue", true, 3, 3, 0));
        assertEquals(TeamBalance.Verdict.FULL, TeamBalance.check("", "Blue", false, 5, 3, 0));
        assertEquals(TeamBalance.Verdict.BAD, TeamBalance.check("", null, false, 0, 0, 0));
        // кулдаун не мешает первому выбору команды
        assertEquals(TeamBalance.Verdict.OK, TeamBalance.check("", "Red", true, 1, 1, 200));
    }

    @Test
    void switchAfterStartOnlyToSmallerTeam() {
        // как в Squad: бой идёт, в синих 6 со мной, в красных 3 → в красных можно
        assertEquals(TeamBalance.Verdict.OK, TeamBalance.check("Blue", "Red", true, 5, 3, 0));
        // поровну — переход сломал бы баланс и после старта
        assertEquals(TeamBalance.Verdict.UNBALANCED, TeamBalance.check("Blue", "Red", true, 2, 3, 0));
        assertEquals(TeamBalance.Verdict.SAME, TeamBalance.check("Red", "red", true, 0, 0, 0));
    }

    @Test
    void cooldownOnlyInBattle() {
        assertEquals(TeamBalance.Verdict.COOLDOWN, TeamBalance.check("Blue", "Red", true, 5, 3, 120));
        // в ожидании кулдауна нет
        assertEquals(TeamBalance.Verdict.OK, TeamBalance.check("Blue", "Red", false, 5, 3, 120));
        // баланс проверяется раньше кулдауна: причина — «в другой команде столько же»
        assertEquals(TeamBalance.Verdict.UNBALANCED, TeamBalance.check("Blue", "Red", true, 2, 3, 120));
        assertTrue(TeamBalance.startsCooldown("Blue", true));
        assertFalse(TeamBalance.startsCooldown("", true));
        assertFalse(TeamBalance.startsCooldown("Red", false));
    }

    @Test
    void switchCooldownSeconds() {
        assertEquals(0, TeamBalance.switchSecondsLeft(0, 5_000));
        assertEquals(300, TeamBalance.switchSecondsLeft(1_000, 1_000));
        assertEquals(1, TeamBalance.switchSecondsLeft(1_000, 300_500));
        assertEquals(0, TeamBalance.switchSecondsLeft(1_000, 301_000));
        // сразу после смены — ровно 5 мин, не больше (финал 30.11: «398 с» — на кадре было 294 с через 6 с)
        assertEquals(TeamBalance.SWITCH_COOLDOWN_SECONDS, TeamBalance.switchSecondsLeft(10_000, 10_000));
        assertEquals(294, TeamBalance.switchSecondsLeft(10_000, 16_000));
        // часы ушли назад — всё равно не больше полного кулдауна
        assertEquals(TeamBalance.SWITCH_COOLDOWN_SECONDS, TeamBalance.switchSecondsLeft(500_000, 1_000));
    }

    @Test
    void switchOnlyToSmallerTeam() {
        // я в синих: синих 3 вместе со мной (2 без меня), красных 2 → можно
        assertEquals(TeamBalance.Verdict.OK, TeamBalance.check("Blue", "Red", false, 2, 2, 0));
        // поровну (3 на 3): переход дал бы 2 на 4
        assertEquals(TeamBalance.Verdict.UNBALANCED, TeamBalance.check("Blue", "Red", false, 2, 3, 0));
        assertEquals(TeamBalance.Verdict.UNBALANCED, TeamBalance.check("Red", "Blue", false, 4, 1, 0));
        assertEquals(TeamBalance.Verdict.OK, TeamBalance.check("Red", "Blue", false, 0, 3, 0));
    }
}
