package com.pwp.api.progress;

import java.util.Locale;

/**
 * Ранг роли (фича 9 AAS): только внешний знак у ника, без бонусов в бою. Уровень 1–20 за время игры ролью: 1 очко за
 * 10 минут. До следующего уровня: 3 очка (уровни 1–4), 6 (5–10), 8 (11–12), 10 (13–16), 12 (17–19) — всего 140 очков,
 * около 23 часов на роль. Одна формула для мода (значок, Арсенал) и core (запись матча): исходник компилируют оба.
 *
 * <p>Ключ роли — имя кита в нижнем регистре через «_» ({@link #roleKey}), без фракции: «Стрелок» Украины и России —
 * одна роль.
 */
public final class RoleRank {
    private RoleRank() {}

    public static final int MAX_LEVEL = 20;
    public static final int SECONDS_PER_POINT = 600;
    /** Значок у ника — с этого уровня (уровень 1 у всех, он не информативен). */
    public static final int BADGE_FROM = 2;

    /** Очков до следующего уровня с уровня {@code level} (на 20-м — 0). */
    public static int cost(int level) {
        if (level >= MAX_LEVEL) return 0;
        if (level <= 4) return 3;
        if (level <= 10) return 6;
        if (level <= 12) return 8;
        if (level <= 16) return 10;
        return 12;
    }

    /** Очков всего до уровня {@code level} (до 1-го — 0, до 20-го — 140). */
    public static int pointsTo(int level) {
        int sum = 0;
        for (int l = 1; l < Math.min(level, MAX_LEVEL); l++) sum += cost(l);
        return sum;
    }

    public static int points(long seconds) {
        return (int) Math.min(Integer.MAX_VALUE, Math.max(0, seconds) / SECONDS_PER_POINT);
    }

    public static int level(long seconds) {
        int pts = points(seconds);
        int level = 1;
        while (level < MAX_LEVEL && pts >= pointsTo(level + 1)) level++;
        return level;
    }

    /** Доля пути к следующему уровню (0…1; на 20-м — 1). */
    public static float progress(long seconds) {
        int level = level(seconds);
        if (level >= MAX_LEVEL) return 1F;
        int into = points(seconds) - pointsTo(level);
        return Math.max(0F, Math.min(1F, into / (float) cost(level)));
    }

    /** Ключ роли из имени кита: «Drone Operator» → «drone_operator»; пусто/«Unassigned» — "" (не роль). */
    public static String roleKey(String kitName) {
        if (kitName == null) return "";
        String k = kitName.trim()
                .toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "_")
                .replaceAll("^_+|_+$", "");
        if (k.isEmpty() || k.equals("unassigned") || k.length() > 32) return "";
        return k;
    }
}
