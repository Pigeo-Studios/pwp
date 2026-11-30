package com.pwp.api.feedback;

import java.util.List;

/**
 * Лимиты «Баг или идея» — одна формула для сервера мода и core (исходник компилируют pwp-core и core-service).
 * Длина текста игрока и частота отправки: не чаще раза в {@link #COOLDOWN_MINUTES} мин и не больше {@link #PER_DAY}
 * за скользящие сутки. Решает core по записям {@code player_feedback} — лимит переживает перезапуск и смену сервера
 * (каждый матч — новый процесс, память сервера тут не годится). Модераторам лимит тот же: иначе спам с «прав» не
 * отличить от спама игрока.
 */
public final class FeedbackLimits {
    /** Текст игрока: от 10 до 2000 символов. */
    public static final int MIN_TEXT = 10;

    public static final int MAX_TEXT = 2000;

    public static final int COOLDOWN_MINUTES = 3;

    /** Сообщений за скользящие 24 ч. */
    public static final int PER_DAY = 10;

    public static final long DAY_MS = 24L * 60 * 60 * 1000;

    private FeedbackLimits() {}

    /**
     * Отказ по частоте: сколько ждать и по какому правилу; {@link #NONE} — можно отправлять.
     *
     * @param daily true — исчерпан суточный лимит (а не кулдаун между сообщениями)
     */
    public record Wait(long seconds, boolean daily) {
        public boolean allowed() {
            return seconds <= 0;
        }

        /** Аргумент для текста отказа: минуты (кулдаун) или часы (сутки), округление вверх. */
        public long displayAmount() {
            long unit = daily ? 3600 : 60;
            return Math.max(1, (seconds + unit - 1) / unit);
        }
    }

    public static final Wait NONE = new Wait(0, false);

    /**
     * @param sentMs время прошлых сообщений игрока (любой порядок; старше суток можно не передавать — не считаются)
     */
    public static Wait check(List<Long> sentMs, long nowMs) {
        if (sentMs == null || sentMs.isEmpty()) return NONE;
        long newest = Long.MIN_VALUE;
        int inDay = 0;
        for (Long t : sentMs) {
            if (t == null) continue;
            newest = Math.max(newest, t);
            if (t > nowMs - DAY_MS) inDay++;
        }
        if (inDay >= PER_DAY) {
            // окно освободится, когда самое старое из последних PER_DAY выйдет за сутки
            long oldestOfLast = nthNewest(sentMs, nowMs, PER_DAY);
            return new Wait(seconds(oldestOfLast + DAY_MS - nowMs), true);
        }
        if (newest == Long.MIN_VALUE) return NONE;
        long left = newest + COOLDOWN_MINUTES * 60_000L - nowMs;
        return left > 0 ? new Wait(seconds(left), false) : NONE;
    }

    /** N-е по свежести время внутри суток (1 — самое новое). */
    private static long nthNewest(List<Long> sentMs, long nowMs, int n) {
        long[] in = sentMs.stream()
                .filter(t -> t != null && t > nowMs - DAY_MS)
                .mapToLong(Long::longValue)
                .sorted()
                .toArray();
        return in[in.length - n];
    }

    private static long seconds(long ms) {
        return ms <= 0 ? 0 : (ms + 999) / 1000;
    }
}
