package com.pwp.api.support;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pwp.api.cosmetics.CosmeticRules;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class SupportRulesTest {
    private static final long M = SupportRules.MONTH_MS;

    @Test
    void extendFromNowOrFromUntil() {
        long now = 1_000_000L;
        SupportRules.State s = SupportRules.extend(SupportRules.State.NONE, now, 1, 1);
        assertEquals(now + M, s.until(1));
        assertEquals(1, s.months());
        assertTrue(s.active(now));
        assertEquals(1, s.tier(now));
        // продление до конца срока — от прежнего «до», не от «сейчас»
        SupportRules.State s2 = SupportRules.extend(s, now + 10, 1, 2);
        assertEquals(now + 3 * M, s2.until(1));
        assertEquals(3, s2.months());
        // срок истёк — заново от «сейчас», стаж копится
        long later = now + 10 * M;
        SupportRules.State s3 = SupportRules.extend(s2, later, 1, 1);
        assertEquals(later + M, s3.until(1));
        assertEquals(4, s3.months());
        assertFalse(s2.active(later));
        assertEquals(0, s2.tier(later));
    }

    @Test
    void highestLiveTierWinsThenFallsBack() {
        long now = 0;
        // «Гвардия» на месяц и «Союзник» на три
        SupportRules.State s = SupportRules.extend(SupportRules.State.NONE, now, 3, 1);
        s = SupportRules.extend(s, now, 1, 3);
        assertEquals(3, s.tier(now));
        assertEquals(1, s.tier(now + M + 1));
        assertEquals(0, s.tier(now + 3 * M + 1));
        assertEquals(3 * M, s.untilMs());
        assertEquals(4, s.months());
        // то же из сроков, как их шлёт core
        assertEquals(3, SupportRules.tier(new long[] {3 * M, 0, M}, now));
        assertEquals(1, SupportRules.tier(new long[] {3 * M, 0, M}, M + 1));
        assertEquals(0, SupportRules.tier(null, now));
        assertEquals(0, SupportRules.tier(new long[] {5}, 10));
    }

    @Test
    void revokeUndoesGrantExactly() {
        long now = 5_000L;
        SupportRules.State before = SupportRules.extend(SupportRules.State.NONE, now, 2, 2);
        SupportRules.State granted = SupportRules.extend(before, now, 2, 3);
        assertEquals(before, SupportRules.revoke(granted, now, 2, 3));
        // отзыв другой ступени не трогает эту
        SupportRules.State other = SupportRules.revoke(granted, now, 1, 1);
        assertEquals(granted.until(2), other.until(2));
        // забрать больше, чем было — ступени нет, стаж не ниже нуля
        SupportRules.State gone = SupportRules.revoke(before, now, 2, 12);
        assertEquals(0, gone.until(2));
        assertEquals(0, gone.months());
    }

    @Test
    void monthsAndTierBounds() {
        assertThrows(IllegalArgumentException.class, () -> SupportRules.extend(null, 0, 1, 0));
        assertThrows(IllegalArgumentException.class, () -> SupportRules.extend(null, 0, 1, 13));
        assertThrows(IllegalArgumentException.class, () -> SupportRules.extend(null, 0, 0, 1));
        assertThrows(IllegalArgumentException.class, () -> SupportRules.extend(null, 0, 4, 1));
        assertThrows(IllegalArgumentException.class, () -> SupportRules.revoke(null, 0, 1, -1));
        assertTrue(SupportRules.validMonths(12));
        assertTrue(SupportRules.validTier(SupportRules.TIERS));
    }

    @Test
    void daysLeftRoundsUp() {
        long day = 24L * 3600 * 1000;
        assertEquals(0, SupportRules.daysLeft(0, 100));
        assertEquals(1, SupportRules.daysLeft(100 + 1, 100));
        assertEquals(30, SupportRules.daysLeft(M, 0));
        assertEquals(2, SupportRules.daysLeft(day + 1, 0));
    }

    @Test
    void stagesMatchEarnedTitles() {
        assertEquals(0, SupportRules.stage(0));
        assertEquals(1, SupportRules.stage(2));
        assertEquals(6, SupportRules.stage(11));
        assertEquals(12, SupportRules.stage(40));
        assertEquals(3, SupportRules.nextStage(1));
        assertEquals(0, SupportRules.nextStage(12));
        for (int s : SupportRules.STAGES) {
            CosmeticRules.Earned e = CosmeticRules.earned("title_support_" + s);
            assertEquals(CosmeticRules.Track.SUPPORT, e.track());
            assertEquals(s, e.threshold());
        }
        assertEquals(
                CosmeticRules.Track.SUPPORT_GOAL,
                CosmeticRules.earned(SupportGoal.DEFAULT_REWARD).track());
    }

    @Test
    void supportTitlesComeFromMonthsNotStats() {
        CosmeticRules.Progress p =
                new CosmeticRules.Progress(1, null, Map.of(CosmeticRules.SUPPORT_MONTHS, 3L), Map.of(), 0);
        Set<String> due = Set.copyOf(CosmeticRules.due(p, Set.of()).stream()
                .map(CosmeticRules.Earned::skinId)
                .toList());
        assertTrue(due.contains("title_support_1"));
        assertTrue(due.contains("title_support_3"));
        assertFalse(due.contains("title_support_6"));
        // награда за цель — только выдачей core, не по счётчикам
        assertFalse(due.contains(SupportGoal.DEFAULT_REWARD));
        assertEquals(
                "support_goal",
                CosmeticRules.howToGet(SupportGoal.DEFAULT_REWARD, 0).kind());
        assertEquals(new CosmeticRules.How("support", 6), CosmeticRules.howToGet("title_support_6", 0));
    }

    @Test
    void monthKeyIsUtc() {
        assertEquals("1970-01", SupportRules.monthKey(0));
        assertEquals("2026-12", SupportRules.monthKey(1_796_083_200_000L)); // 2026-12-01T00:00Z
        assertEquals("2026-11", SupportRules.monthKey(1_796_083_200_000L - 1));
    }

    @Test
    void goalProgressAndValidation() {
        SupportGoal.Goal g = new SupportGoal.Goal("2026-12", 5000, 3200, null);
        assertFalse(g.reached());
        assertEquals(0.64, g.fraction(), 1e-9);
        assertEquals(SupportGoal.DEFAULT_REWARD, g.rewardOrDefault());
        SupportGoal.Goal done = new SupportGoal.Goal("2026-12", 5000, 5100, "title_x");
        assertTrue(done.reached());
        assertEquals(1.0, done.fraction());
        assertEquals("title_x", done.rewardOrDefault());
        assertTrue(SupportGoal.newlyReached(g, done));
        assertFalse(SupportGoal.newlyReached(done, done));
        assertTrue(SupportGoal.newlyReached(null, done));
        // без цели не «закрыта»
        assertFalse(new SupportGoal.Goal("2026-12", 0, 100, "").reached());
        assertNull(SupportGoal.validate("2026-12", 5000, 0));
        assertEquals("month", SupportGoal.validate("2026-13", 5000, 0));
        assertEquals("month", SupportGoal.validate("26-1", 5000, 0));
        assertEquals("target", SupportGoal.validate("2026-12", SupportGoal.MAX_CENTS + 1, 0));
        assertEquals("raised", SupportGoal.validate("2026-12", 1, -1));
        assertEquals("32", SupportGoal.money(3200));
        assertEquals("32.50", SupportGoal.money(3250));
        assertEquals("0.05", SupportGoal.money(5));
    }
}
