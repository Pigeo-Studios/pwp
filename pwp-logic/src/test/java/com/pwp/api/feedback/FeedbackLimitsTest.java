package com.pwp.api.feedback;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** «Баг или идея»: кулдаун между сообщениями и лимит за сутки (решает core по БД). */
class FeedbackLimitsTest {
    private static final long MIN = 60_000L;
    private static final long NOW = 100L * FeedbackLimits.DAY_MS;

    @Test
    void firstMessageAllowed() {
        assertTrue(FeedbackLimits.check(List.of(), NOW).allowed());
        assertTrue(FeedbackLimits.check(null, NOW).allowed());
    }

    @Test
    void cooldownBetweenMessages() {
        long cd = FeedbackLimits.COOLDOWN_MINUTES * MIN;
        FeedbackLimits.Wait w = FeedbackLimits.check(List.of(NOW), NOW);
        assertFalse(w.allowed());
        assertFalse(w.daily());
        assertEquals(cd / 1000, w.seconds());
        assertEquals(FeedbackLimits.COOLDOWN_MINUTES, w.displayAmount());
        assertEquals(1, FeedbackLimits.check(List.of(NOW - cd + 500), NOW).seconds());
        assertEquals(1, FeedbackLimits.check(List.of(NOW - cd + 500), NOW).displayAmount());
        assertTrue(FeedbackLimits.check(List.of(NOW - cd), NOW).allowed());
        // считается от самого свежего, порядок списка не важен
        assertFalse(
                FeedbackLimits.check(List.of(NOW - 10 * MIN, NOW - MIN), NOW).allowed());
    }

    @Test
    void dailyCap() {
        List<Long> sent = new ArrayList<>();
        // PER_DAY сообщений с шагом 1 ч, последнее — час назад (кулдаун уже прошёл)
        for (int i = FeedbackLimits.PER_DAY; i >= 1; i--) sent.add(NOW - i * 60 * MIN);
        FeedbackLimits.Wait w = FeedbackLimits.check(sent, NOW);
        assertFalse(w.allowed());
        assertTrue(w.daily());
        long oldest = NOW - FeedbackLimits.PER_DAY * 60 * MIN;
        assertEquals((oldest + FeedbackLimits.DAY_MS - NOW) / 1000, w.seconds());
        assertEquals(24 - FeedbackLimits.PER_DAY, w.displayAmount());
        // самое старое вышло за сутки — снова можно
        assertTrue(FeedbackLimits.check(sent, oldest + FeedbackLimits.DAY_MS).allowed());
    }

    @Test
    void olderThanDayIgnored() {
        List<Long> sent = new ArrayList<>();
        for (int i = 0; i < 50; i++) sent.add(NOW - FeedbackLimits.DAY_MS - i * MIN);
        assertTrue(FeedbackLimits.check(sent, NOW).allowed());
    }

    @Test
    void textBoundsLongEnoughForIdeas() {
        assertTrue(FeedbackLimits.MAX_TEXT >= 2000);
        assertTrue(FeedbackRules.MAX_TEXT == FeedbackLimits.MAX_TEXT);
    }
}
