package com.pwp.core.api;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Срок бана из ввода модератора: {@code 30m}, {@code 2h}, {@code 7d}, {@code 2w}, число без буквы — часы;
 * {@code perm}/{@code 0}/пусто — навсегда. Раньше мусор («7дн», «abc») молча превращался в вечный бан — теперь
 * это ошибка ввода. Тест — {@code BanDurationTest}.
 */
public final class BanDuration {
    private BanDuration() {}

    /** Навсегда. */
    public static final int PERMANENT = 0;
    /** Ввод не разобран — бан не выдавать, вернуть ошибку. */
    public static final int INVALID = -1;
    /** Потолок срока: 10 лет — дальше это «навсегда», пусть пишут perm. */
    public static final int MAX_MINUTES = 10 * 365 * 1440;

    private static final Pattern P = Pattern.compile("([0-9]{1,7})([mhdw]?)");

    /** Минуты (> 0), {@link #PERMANENT} или {@link #INVALID}. */
    public static int minutes(String s) {
        if (s == null) return PERMANENT;
        String t = s.trim().toLowerCase(Locale.ROOT);
        if (t.isEmpty() || t.equals("perm") || t.equals("permanent") || t.equals("0")) return PERMANENT;
        Matcher m = P.matcher(t);
        if (!m.matches()) return INVALID;
        long n = Long.parseLong(m.group(1));
        long mul = switch (m.group(2)) {
            case "m" -> 1;
            case "d" -> 1440;
            case "w" -> 7 * 1440;
            default -> 60; // «h» и число без буквы — часы
        };
        long total = n * mul;
        return total <= 0 || total > MAX_MINUTES ? INVALID : (int) total;
    }
}
