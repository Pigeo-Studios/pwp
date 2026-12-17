package com.pwp.api.social;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

/**
 * Симуляция баланса уровня клана ({@code docs/QUESTS_CLANS_SEASONS_PLAN.md} §2.2, §7.2): кланы 3 / 8 / 25 активных
 * бойцов, у каждого 8 матчей в неделю по 120 очков, в отряде с соклановцем; контракт — в среднем между серебром и
 * золотом (800). Большой клан должен расти быстрее, но не в разы; малому — 10-й уровень за полгода, не за год.
 */
class ClanBalanceTest {
    private static final int MATCHES_PER_WEEK = 8;
    private static final int SCORE = 120;
    private static final int CONTRACT_XP = 800;

    /** Недель до последнего уровня; после него — сколько звёзд престижа за {@code extraWeeks}. */
    private static int weeksToMax(int active) {
        long xp = 0;
        for (int week = 1; week <= 200; week++) {
            int earned = 0;
            for (int i = 0; i < active * MATCHES_PER_WEEK; i++) {
                int gain = ClanLevels.matchXp(SCORE, true);
                int got = ClanLevels.matchXpAllowed(xp, earned, gain, active);
                earned += got;
                xp += got;
            }
            xp += CONTRACT_XP;
            if (ClanLevels.level(xp) >= ClanLevels.MAX_LEVEL) return week;
        }
        return Integer.MAX_VALUE;
    }

    @Test
    void bigClanFasterButNotByMultiples() {
        int small = weeksToMax(3), mid = weeksToMax(8), big = weeksToMax(25);
        assertTrue(big < mid && mid < small, small + " / " + mid + " / " + big);
        assertTrue(small <= 26, "малому клану 10-й уровень — не дольше полугода: " + small);
        assertTrue(big >= 6, "большой клан не пролетает уровни за месяц: " + big);
        assertTrue(small <= big * 2.5, "разрыв не больше 2,5 раза: " + small + " / " + big);
    }

    @Test
    void capOnlyBeforeMaxLevel() {
        assertEquals(300 + 40 * 5, ClanLevels.weekMatchCap(5));
        assertEquals(0, ClanLevels.matchXpAllowed(0, 500, 18, 5));
        assertEquals(10, ClanLevels.matchXpAllowed(0, 490, 18, 5));
        long max = ClanLevels.levelStart(ClanLevels.MAX_LEVEL);
        assertEquals(18, ClanLevels.matchXpAllowed(max, 10_000, 18, 5));
    }

    @Test
    void prestigeStarsAfterMaxLevel() {
        long max = ClanLevels.levelStart(ClanLevels.MAX_LEVEL);
        assertEquals(0, ClanLevels.prestigeGain(0, 500));
        assertEquals(100, ClanLevels.prestigeGain(max - 400, 500));
        assertEquals(500, ClanLevels.prestigeGain(max + 1, 500));
        assertEquals(0, ClanLevels.stars(4999));
        assertEquals(1, ClanLevels.stars(5000));
        assertEquals(ClanLevels.MAX_STARS, ClanLevels.stars(1_000_000));
    }
}
