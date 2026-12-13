package com.pwp.core.auth;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Правила игрового аккаунта (регистрация на сайте, в лаунчере и в боте, новый пароль). Логин = ник в игре: Minecraft режет ник до 16
 * символов, сайт и {@code /profile} ищут {@code [A-Za-z0-9_]{1,16}}. Те же правила проверяет бот
 * ({@code bots/auth_handlers/rules.py}) — ответ core тогда не нужен, но core не доверяет боту.
 *
 * <p>Ошибки — короткие коды: бот переводит их игроку ({@code rules.translate_error}).
 */
public final class AccountRules {
    private AccountRules() {}

    public static final int NICK_MIN = 3;
    public static final int NICK_MAX = 16;
    public static final int PASSWORD_MIN = 8;
    public static final int PASSWORD_MAX = 64;
    private static final Pattern NICK = Pattern.compile("[A-Za-z0-9_]{" + NICK_MIN + "," + NICK_MAX + "}");

    /** null — ник подходит; иначе код ошибки. */
    public static String nickError(String nick) {
        if (nick == null || nick.isEmpty()) return "nick_required";
        if (nick.length() < NICK_MIN || nick.length() > NICK_MAX) return "nick_length";
        if (!NICK.matcher(nick).matches()) return "nick_chars";
        return null;
    }

    /** null — пароль подходит; иначе код ошибки. Совпадение с ником — без учёта регистра. */
    public static String passwordError(String password, String nick) {
        if (password == null || password.isEmpty()) return "password_required";
        if (password.length() < PASSWORD_MIN) return "password_short";
        if (password.length() > PASSWORD_MAX) return "password_long";
        if (password.isBlank()) return "password_short";
        if (nick != null && password.toLowerCase(Locale.ROOT).equals(nick.toLowerCase(Locale.ROOT))) {
            return "password_is_nick";
        }
        return null;
    }
}
