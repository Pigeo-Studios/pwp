package com.pwp.api.feedback;

import java.util.List;
import java.util.regex.Pattern;

/**
 * Связь с автором бага: Telegram или Discord на выбор игрока. Хранится одной строкой {@code tg:ник} / {@code ds:ник}.
 * Видят только админы (в публичное API не попадает). Общее для core и модов.
 */
public final class FeedbackContact {
    public static final String TELEGRAM = "tg";
    public static final String DISCORD = "ds";
    public static final List<String> TYPES = List.of(TELEGRAM, DISCORD);

    /** Сколько символов игрок может ввести (с «https://t.me/»). */
    public static final int MAX_INPUT = 48;

    private static final Pattern TG_NICK = Pattern.compile("[A-Za-z][A-Za-z0-9_]{4,31}");
    /** Новые ники Discord и старые «Имя#1234». */
    private static final Pattern DS_NICK = Pattern.compile("[A-Za-z0-9_.]{2,32}(#\\d{4})?");

    private static final Pattern TG_PREFIX = Pattern.compile("(?i)^(https?://)?(t\\.me|telegram\\.me)/");

    private FeedbackContact() {}

    /** То, что ввёл игрок, → {@code тип:ник}; "" — не похоже на ник этого мессенджера. */
    public static String pack(String type, String input) {
        if (type == null || input == null || !TYPES.contains(type)) return "";
        String s = input.strip();
        if (TELEGRAM.equals(type)) s = TG_PREFIX.matcher(s).replaceFirst("");
        if (s.startsWith("@")) s = s.substring(1);
        Pattern nick = TELEGRAM.equals(type) ? TG_NICK : DS_NICK;
        return nick.matcher(s).matches() ? type + ":" + s : "";
    }

    /** Строка уже в виде {@code тип:ник} и проходит правила. */
    public static boolean valid(String packed) {
        if (packed == null || packed.length() < 4 || packed.charAt(2) != ':') return false;
        return pack(packed.substring(0, 2), packed.substring(3)).equals(packed);
    }

    /** Тип из {@code тип:ник}; "" — нет контакта. */
    public static String type(String packed) {
        return valid(packed) ? packed.substring(0, 2) : "";
    }

    public static String nick(String packed) {
        return valid(packed) ? packed.substring(3) : "";
    }
}
