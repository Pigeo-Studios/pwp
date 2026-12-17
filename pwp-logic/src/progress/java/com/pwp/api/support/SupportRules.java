package com.pwp.api.support;

import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;

/**
 * «Поддержка PWP» ({@code docs/SUPPORT.md}): статус со сроком и ступенью ({@link #TIERS}: 1 — младшая … 3 —
 * старшая; ступень — уровень подписки на сервисе сбора, старшая включает всё младших). У каждой ступени свой срок «до»:
 * владелец выдаёт «ступень N, +M мес.» — срок этой ступени продлевается от большего из «сейчас» и прежнего «до», стаж
 * (месяцы любой ступени) копится и не сгорает. Действует старшая ступень с неистёкшим сроком: поддержал «Гвардией» на
 * месяц и «Союзником» на три — сначала месяц «Гвардии», потом «Союзник». Отзыв тех же M мес. той же ступени отменяет
 * ошибочную выдачу ровно. Силы в бою статус не даёт (правила, п. 10.1): значок у ника, место в очереди за персоналом,
 * титулы за стаж, эффекты в лобби по ступени. Общие с core: одна формула в игре и в базе.
 */
public final class SupportRules {
    private SupportRules() {}

    /** Месяц поддержки — 30 суток (срок «до» считается в мс настенного времени). */
    public static final long MONTH_MS = 30L * 24 * 3600 * 1000;

    /** Сколько месяцев можно выдать или забрать за раз. */
    public static final int MAX_GRANT_MONTHS = 12;

    /** Ступеней поддержки (1…TIERS); 0 — нет поддержки. */
    public static final int TIERS = 3;

    /** Ступени стажа (мес.) — титулы {@code title_support_<N>} ({@code CosmeticRules.Track.SUPPORT}). */
    public static final int[] STAGES = {1, 3, 6, 12};

    /** Статус игрока: срок «до» каждой ступени (мс, 0 — нет) и стаж за всё время. */
    public record State(long until1, long until2, long until3, int months) {
        public static final State NONE = new State(0, 0, 0, 0);

        public State {
            until1 = Math.max(0, until1);
            until2 = Math.max(0, until2);
            until3 = Math.max(0, until3);
            months = Math.max(0, months);
        }

        /** Срок ступени {@code tier} (1…3; иное — 0). */
        public long until(int tier) {
            return switch (tier) {
                case 1 -> until1;
                case 2 -> until2;
                case 3 -> until3;
                default -> 0;
            };
        }

        /** Поддерживает до (самый поздний срок любой ступени; 0 — никогда). */
        public long untilMs() {
            return Math.max(until1, Math.max(until2, until3));
        }

        public boolean active(long nowMs) {
            return SupportRules.active(untilMs(), nowMs);
        }

        /** Действующая ступень сейчас (0 — не поддерживает). */
        public int tier(long nowMs) {
            for (int t = TIERS; t >= 1; t--) if (SupportRules.active(until(t), nowMs)) return t;
            return 0;
        }

        State with(int tier, long until, int months) {
            return new State(
                    tier == 1 ? until : until1, tier == 2 ? until : until2, tier == 3 ? until : until3, months);
        }
    }

    /** Действующая ступень по срокам ступеней (как прислал core: {@code [до1, до2, до3]}). */
    public static int tier(long[] untils, long nowMs) {
        if (untils == null) return 0;
        for (int t = Math.min(TIERS, untils.length); t >= 1; t--) if (active(untils[t - 1], nowMs)) return t;
        return 0;
    }

    public static boolean active(long untilMs, long nowMs) {
        return untilMs > nowMs;
    }

    public static boolean validTier(int tier) {
        return tier >= 1 && tier <= TIERS;
    }

    /** Можно ли выдать/забрать столько месяцев за раз. */
    public static boolean validMonths(int months) {
        return months >= 1 && months <= MAX_GRANT_MONTHS;
    }

    /** «Ступень N, +M мес.»: срок ступени — от большего из «сейчас» и прежнего «до», стаж +M. Неверное — исключение. */
    public static State extend(State s, long nowMs, int tier, int months) {
        check(tier, months);
        State cur = s == null ? State.NONE : s;
        long base = Math.max(nowMs, cur.until(tier));
        return cur.with(tier, base + months * MONTH_MS, cur.months() + months);
    }

    /** Отзыв M мес. ступени N (ошибочная выдача): срок −M (дошёл до «сейчас» — ступени нет), стаж −M, не ниже 0. */
    public static State revoke(State s, long nowMs, int tier, int months) {
        check(tier, months);
        State cur = s == null ? State.NONE : s;
        long until = cur.until(tier) - months * MONTH_MS;
        return cur.with(tier, until > nowMs ? until : 0, cur.months() - months);
    }

    private static void check(int tier, int months) {
        if (!validTier(tier)) throw new IllegalArgumentException("tier");
        if (!validMonths(months)) throw new IllegalArgumentException("months");
    }

    /** Осталось дней (с округлением вверх; статуса нет — 0). */
    public static int daysLeft(long untilMs, long nowMs) {
        if (!active(untilMs, nowMs)) return 0;
        long day = 24L * 3600 * 1000;
        return (int) Math.min(Integer.MAX_VALUE, (untilMs - nowMs + day - 1) / day);
    }

    /** Достигнутая ступень стажа (0 — ещё нет). */
    public static int stage(int months) {
        int out = 0;
        for (int s : STAGES) if (months >= s) out = s;
        return out;
    }

    /** Следующая ступень стажа (0 — все пройдены). */
    public static int nextStage(int months) {
        for (int s : STAGES) if (months < s) return s;
        return 0;
    }

    /** Месяц цели сбора «ГГГГ-ММ» (UTC) по моменту. */
    public static String monthKey(long epochMs) {
        return YearMonth.from(Instant.ofEpochMilli(epochMs).atZone(ZoneOffset.UTC))
                .toString();
    }
}
