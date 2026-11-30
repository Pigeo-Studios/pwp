package com.pwp.api.moderation;

import java.util.Locale;

/**
 * Правила обращений (жалоба на игрока и просьба о помощи): одни для модов и core-service. Core — единственный, кто
 * их применяет всерьёз (он видит все серверы), игровой сервер — только пока core недоступен.
 *
 * <p>Главное правило против спама: у автора одно открытое обращение на один предмет (жалоба — на игрока, помощь —
 * одна на всех). Повтор не создаёт новую строку в очереди модератора, а дописывается в открытую.
 */
public final class TicketRules {
    private TicketRules() {}

    public static final String REPORT = "report";
    public static final String HELP = "help";
    /** Причина у просьбы о помощи (у жалоб — из {@code ReportService.REASONS}). */
    public static final String HELP_REASON = "help";

    /** Автор автоматических жалоб (тимкиллы): лимиты на него не действуют. */
    public static final String SYSTEM_UUID = "00000000-0000-0000-0000-000000000000";

    /** Открытых обращений у одного игрока одновременно. */
    public static final int OPEN_MAX = 5;
    /** Новых обращений за час. */
    public static final int NEW_PER_HOUR_MAX = 10;
    /** После закрытия жалобы на игрока тот же автор не может сразу жаловаться на него снова. */
    public static final long SAME_TARGET_AFTER_CLOSE_MS = 15 * 60_000L;
    /** Сообщений в переписке одного обращения. */
    public static final int MESSAGES_MAX = 30;
    /** Длина сообщения игрока и ответа админа. */
    public static final int TEXT_MAX = 200;

    /** Чем модератор закрыл обращение: код уходит автору (ключ lang по коду). */
    public enum Verdict {
        ACTION,
        CLEAN,
        UNCLEAR,
        ANSWERED,
        REJECTED;

        public String code() {
            return name().toLowerCase(Locale.ROOT);
        }

        /** {@code null} — нет такого кода. */
        public static Verdict parse(String code) {
            for (Verdict v : values()) if (v.code().equals(code)) return v;
            return null;
        }
    }

    public enum Decision {
        CREATE,
        MERGE,
        LIMIT_OPEN,
        LIMIT_RATE,
        LIMIT_RECENT,
        LIMIT_MESSAGES;

        public String code() {
            return name().toLowerCase(Locale.ROOT);
        }

        public static Decision parse(String code) {
            for (Decision d : values()) if (d.code().equals(code)) return d;
            return null;
        }

        public boolean accepted() {
            return this == CREATE || this == MERGE;
        }
    }

    /**
     * Что известно о прошлых обращениях автора.
     *
     * @param openSame есть открытое обращение на тот же предмет
     * @param openSameMessages сколько в нём сообщений
     * @param open открытых обращений у автора всего
     * @param lastHour создано автором за последний час
     * @param closedSameAt когда закрыли последнее обращение на тот же предмет; 0 — не было (для помощи всегда 0)
     */
    public record Past(boolean openSame, int openSameMessages, int open, int lastHour, long closedSameAt) {
        public static final Past NONE = new Past(false, 0, 0, 0, 0L);
    }

    public static Decision decide(boolean system, Past past, long now) {
        if (past.openSame()) {
            return past.openSameMessages() >= MESSAGES_MAX ? Decision.LIMIT_MESSAGES : Decision.MERGE;
        }
        if (system) return Decision.CREATE;
        if (past.closedSameAt() > 0 && now - past.closedSameAt() < SAME_TARGET_AFTER_CLOSE_MS) {
            return Decision.LIMIT_RECENT;
        }
        if (past.open() >= OPEN_MAX) return Decision.LIMIT_OPEN;
        if (past.lastHour() >= NEW_PER_HOUR_MAX) return Decision.LIMIT_RATE;
        return Decision.CREATE;
    }

    /** Текст без управляющих символов, не длиннее {@code max}. */
    public static String clean(String s, int max) {
        String t = s == null ? "" : s.replaceAll("\\p{Cntrl}", " ").trim();
        return t.length() > max ? t.substring(0, max) : t;
    }
}
