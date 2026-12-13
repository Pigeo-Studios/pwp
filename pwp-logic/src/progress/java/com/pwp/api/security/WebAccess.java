package com.pwp.api.security;

import java.util.Locale;

/**
 * Вход на сайт и одноразовые коды аккаунта (docs/LAUNCH_PROGRAM.md, волна 2): срок веб-сессии со скольжением, коды
 * «лаунчер → сайт» и «сайт → бот» (привязка Telegram), формат кода восстановления.
 *
 * <p>Веб-сессия живёт {@link #SESSION_MS} с последнего обращения; продлевается не чаще раза в {@link #TOUCH_MS} (не
 * писать в базу на каждый запрос). Код восстановления — {@link #RECOVERY_LEN} знаков из {@link #RECOVERY_ALPHABET}
 * (без похожих 0/O, 1/I/L), показывается группами по четыре через дефис; ввод терпит пробелы, дефисы и регистр.
 */
public final class WebAccess {
    private WebAccess() {}

    public static final long DAY_MS = 24 * 60 * 60_000L;
    /** Веб-сессия: срок с последнего обращения. */
    public static final long SESSION_MS = 30 * DAY_MS;
    /** Продлевать срок не чаще. */
    public static final long TOUCH_MS = 10 * 60_000L;
    /** Код «лаунчер → сайт»: живёт минуту, один раз. */
    public static final long WEB_CODE_MS = 60_000L;
    /** Код привязки Telegram по ссылке на бота. */
    public static final long TG_LINK_MS = 15 * 60_000L;

    public static final String RECOVERY_ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";
    public static final int RECOVERY_LEN = 16;

    /** Продлить ли сессию сейчас. */
    public static boolean shouldTouch(long lastSeen, long now) {
        return now - lastSeen >= TOUCH_MS;
    }

    /** Новый срок сессии от этого обращения. */
    public static long expiresAt(long now) {
        return now + SESSION_MS;
    }

    /** Код из {@code RECOVERY_LEN} индексов алфавита в виде {@code ABCD-EFGH-…}. */
    public static String formatRecovery(int[] idx) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < idx.length; i++) {
            if (i > 0 && i % 4 == 0) sb.append('-');
            sb.append(RECOVERY_ALPHABET.charAt(Math.floorMod(idx[i], RECOVERY_ALPHABET.length())));
        }
        return sb.toString();
    }

    /** Введённый код без пробелов и дефисов, заглавными; null — не похоже на код (длина, чужие знаки). */
    public static String normalizeRecovery(String typed) {
        if (typed == null) return null;
        StringBuilder sb = new StringBuilder();
        for (char ch : typed.toUpperCase(Locale.ROOT).toCharArray()) {
            if (ch == '-' || Character.isWhitespace(ch)) continue;
            if (RECOVERY_ALPHABET.indexOf(ch) < 0) return null;
            sb.append(ch);
        }
        return sb.length() == RECOVERY_LEN ? sb.toString() : null;
    }
}
