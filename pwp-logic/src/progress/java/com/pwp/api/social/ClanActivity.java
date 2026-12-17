package com.pwp.api.social;

import java.util.Locale;

/**
 * Активные бойцы и лиги кланов ({@code docs/QUESTS_CLANS_SEASONS_PLAN.md} §7.2). Активный боец — сыграл не меньше
 * {@link #MIN_MATCHES} засчитанных матчей за последние {@link #WINDOW_DAYS} дней. Цели контракта, недельный потолок
 * опыта и рейтинг считаются по активным, а не по всем бойцам: спящие бойцы не мешают клану, а размер сам по себе не
 * даёт места в рейтинге.
 */
public final class ClanActivity {
    private ClanActivity() {}

    public static final int WINDOW_DAYS = 14;
    public static final long WINDOW_MS = WINDOW_DAYS * ClanRules.DAY_MS;
    public static final int MIN_MATCHES = 3;
    /** Сколько хранить отметки матчей бойцов (с запасом к окну). */
    public static final long KEEP_MS = 30 * ClanRules.DAY_MS;

    /** Активен ли боец, сыгравший {@code matchesInWindow} засчитанных матчей за окно. */
    public static boolean isActive(int matchesInWindow) {
        return matchesInWindow >= MIN_MATCHES;
    }

    /** Лига клана по числу активных бойцов. Порядок — от малой к большой. */
    public enum League {
        /** До 5 активных. */
        ZVENO(5),
        /** 6–15 активных. */
        VZVOD(15),
        /** 16 и больше. */
        ROTA(Integer.MAX_VALUE);

        /** Верхняя граница активных бойцов включительно. */
        public final int maxActive;

        League(int maxActive) {
            this.maxActive = maxActive;
        }

        public String id() {
            return name().toLowerCase(Locale.ROOT);
        }

        /** Ключ lang {@code pwp_core.clan.league.<id>}. */
        public String langKey() {
            return "pwp_core.clan.league." + id();
        }

        public static League byId(String id) {
            for (League l : values()) if (l.id().equalsIgnoreCase(id == null ? "" : id.trim())) return l;
            return ZVENO;
        }
    }

    public static League league(int active) {
        for (League l : League.values()) if (active <= l.maxActive) return l;
        return League.ROTA;
    }

    /**
     * Рейтинг клана в лиге — очки сезона на активного бойца (делитель не меньше 2: клан из одного активного не
     * получает рейтинг «на одного»). Округление вниз.
     */
    public static int rating(int seasonPoints, int active) {
        return Math.max(0, seasonPoints) / Math.max(2, active);
    }
}
