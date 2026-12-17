package com.pwp.api.support;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Цель сбора на сервер за месяц ({@code docs/SUPPORT.md}): «€32 из €50». Суммы — в центах (без дробей в базе),
 * вносит владелец в веб-модерации после поступления денег. Цель закрыта — всем, кто сыграл матч в этом месяце (и
 * сыграет до его конца), core выдаёт награду месяца ({@link #DEFAULT_REWARD} или предмет каталога, выбранный
 * владельцем): поддержка работает на всех, а не только на того, кто платил.
 */
public final class SupportGoal {
    private SupportGoal() {}

    /** Награда за закрытую цель, если владелец не выбрал свою (заработанный титул, {@code Track.SUPPORT_GOAL}). */
    public static final String DEFAULT_REWARD = "title_support_goal";

    /** Потолок суммы (центы): 100 000 € — защита от опечатки в лишний ноль-другой. */
    public static final long MAX_CENTS = 10_000_000L;

    private static final Pattern MONTH = Pattern.compile("\\d{4}-(0[1-9]|1[0-2])");

    /** Цель месяца: {@code target} и {@code raised} в центах; {@code reward} — skinId награды (пусто — по умолчанию). */
    public record Goal(String month, long targetCents, long raisedCents, String reward) {
        public Goal {
            targetCents = Math.max(0, targetCents);
            raisedCents = Math.max(0, raisedCents);
            reward = reward == null ? "" : reward.trim();
        }

        public boolean reached() {
            return SupportGoal.reached(targetCents, raisedCents);
        }

        /** Доля 0…1 для шкалы (цели нет — 0). */
        public double fraction() {
            return targetCents <= 0 ? 0 : Math.min(1.0, (double) raisedCents / targetCents);
        }

        /** Что выдать за закрытую цель. */
        public String rewardOrDefault() {
            return reward.isEmpty() ? DEFAULT_REWARD : reward;
        }
    }

    public static boolean reached(long targetCents, long raisedCents) {
        return targetCents > 0 && raisedCents >= targetCents;
    }

    /** Цель закрылась этим изменением (раньше нет, теперь да). */
    public static boolean newlyReached(Goal before, Goal after) {
        return after != null && after.reached() && (before == null || !before.reached());
    }

    public static boolean validMonth(String month) {
        return month != null && MONTH.matcher(month).matches();
    }

    /** Ошибка ввода ({@code month}, {@code target}, {@code raised}) или null — можно сохранять. */
    public static String validate(String month, long targetCents, long raisedCents) {
        if (!validMonth(month)) return "month";
        if (targetCents < 0 || targetCents > MAX_CENTS) return "target";
        if (raisedCents < 0 || raisedCents > MAX_CENTS) return "raised";
        return null;
    }

    /** Сумма для людей: 3200 → «32», 3250 → «32.50». */
    public static String money(long cents) {
        long c = Math.max(0, cents);
        return c % 100 == 0 ? Long.toString(c / 100) : String.format(Locale.ROOT, "%d.%02d", c / 100, c % 100);
    }
}
