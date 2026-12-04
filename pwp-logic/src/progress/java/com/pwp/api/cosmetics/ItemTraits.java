package com.pwp.api.cosmetics;

import java.util.Locale;

/**
 * Что делает экземпляр предмета кейса «моим»: номер {@code #N} (порядковый для скина на весь сервер), износ 0..999
 * (тысячные), узор 0..999 (сдвиг процедурной отделки), гравировка (своё имя). Правила общие для core (выдача при
 * открытии, гравировка) и мода (подписи). Слова износа свои, не из CS.
 */
public final class ItemTraits {
    public static final int WEAR_MAX = 999;
    public static final int PATTERN_MAX = 999;
    public static final int NAMETAG_MAX = 24;
    /** Цена гравировки в Coins. */
    public static final int NAMETAG_PRICE = 150;

    private ItemTraits() {}

    /** Степень износа по тысячным. */
    public enum Wear {
        PRISTINE(70),
        LIGHT(150),
        FIELD(380),
        WORN(450),
        BATTLE(1000);

        /** Верхняя граница (не включая), тысячные. */
        public final int below;

        Wear(int below) {
            this.below = below;
        }

        public String langKey() {
            return "pwp_cosmetics.wear." + name().toLowerCase(Locale.ROOT);
        }
    }

    public static Wear wear(int milli) {
        int m = Math.max(0, Math.min(WEAR_MAX, milli));
        for (Wear w : Wear.values()) if (m < w.below) return w;
        return Wear.BATTLE;
    }

    /** Износ из случайного {@code u ∈ [0,1)} — равномерно 0..999. */
    public static int rollWear(double u) {
        return clampRoll(u, WEAR_MAX);
    }

    /** Узор из случайного {@code u ∈ [0,1)} — 0..999. */
    public static int rollPattern(double u) {
        return clampRoll(u, PATTERN_MAX);
    }

    /** Износ строкой для подписи: {@code 0.123}. */
    public static String wearText(int milli) {
        int m = Math.max(0, Math.min(WEAR_MAX, milli));
        return String.format(Locale.ROOT, "0.%03d", m);
    }

    /** Номер для подписи: {@code #12}; нет номера (старые предметы) — пусто. */
    public static String serialText(Integer serial) {
        return serial == null || serial <= 0 ? "" : "#" + serial;
    }

    /**
     * Гравировка после чистки или null (нельзя): обрезка пробелов, ≤ {@link #NAMETAG_MAX} символов, буквы любых языков,
     * цифры, пробел и {@code - _ . ' ! ?}; §-коды и управляющие символы — нет. Пустая строка = «снять гравировку».
     * Фильтр мата — отдельно, на сервере мода ({@code ChatGuard.filter}).
     */
    public static String cleanNametag(String raw) {
        if (raw == null) return null;
        String s = raw.strip().replaceAll("\\s+", " ");
        if (s.length() > NAMETAG_MAX) return null;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            boolean ok = Character.isLetterOrDigit(c) || c == ' ' || "-_.'!?".indexOf(c) >= 0;
            if (!ok) return null;
        }
        return s;
    }

    private static int clampRoll(double u, int max) {
        double x = Math.min(Math.max(u, 0), Math.nextDown(1.0));
        return (int) Math.floor(x * (max + 1));
    }
}
