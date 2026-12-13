package com.pwp.api.moderation;

/**
 * Мут чата в базе core (волна 3, находка 7 ROADMAP): действует на всех серверах и переживает перезапуск. Срок —
 * как у бана ({@code BanDuration}: минуты, 0 — навсегда). Хранится метка «до» (мс), 0 — навсегда; снятие — удаление.
 * Серверы узнают о мутах тем же опросом, что и о банах ({@code ban-check} → {@code mutes}).
 */
public final class ChatMute {
    private ChatMute() {}

    /** Навсегда. */
    public static final long FOREVER = 0;

    /** Метка «до» по сроку в минутах (0 — навсегда; отрицательное — ошибка, мута нет: -1). */
    public static long until(long minutes, long now) {
        if (minutes < 0) return -1;
        if (minutes == 0) return FOREVER;
        return now + minutes * 60_000L;
    }

    /** Действует ли мут с меткой {@code until} (null — мута нет). */
    public static boolean active(Long until, long now) {
        if (until == null || until < 0) return false;
        return until == FOREVER || until > now;
    }

    /** Сколько минут осталось игроку в тексте отказа (навсегда — -1; округление вверх, минимум 1). */
    public static long minutesLeft(long until, long now) {
        if (until == FOREVER) return -1;
        long ms = until - now;
        return ms <= 0 ? 0 : Math.max(1, (ms + 59_999) / 60_000);
    }
}
