package com.pwp.api.social;

/**
 * Набор в клан ({@code docs/CLAN_ROLES_PLAN.md} §2): закрыт (только приглашения), по заявке (решает офицер), открыт
 * (вступление в один щелчок, если уровень игрока не ниже порога клана). В БД — {@code clans.join_policy}; {@code -1} —
 * не задано, берётся старый флаг {@code recruiting} (миграция без UPDATE).
 */
public final class ClanJoinPolicy {
    private ClanJoinPolicy() {}

    public enum Policy {
        CLOSED,
        REQUEST,
        OPEN;

        public static Policy byId(int id) {
            return id >= 0 && id < values().length ? values()[id] : null;
        }

        /** Ключ lang: {@code pwp_core.clan.set.policy.<имя>}. */
        public String labelKey() {
            return "pwp_core.clan.set.policy." + name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    /** Политика из БД: {@code stored < 0} или чужое число — по старому {@code recruiting}. */
    public static Policy of(int stored, boolean recruiting) {
        Policy p = Policy.byId(stored);
        if (p != null) return p;
        return recruiting ? Policy.REQUEST : Policy.CLOSED;
    }

    /** Старый флаг «набор открыт» для старого кода и сайта. */
    public static boolean recruiting(Policy p) {
        return p != Policy.CLOSED;
    }

    /** Порог уровня в пределах 1..{@link ClanRules#MIN_JOIN_LEVEL_MAX}. */
    public static int clampMinLevel(int level) {
        return Math.max(1, Math.min(ClanRules.MIN_JOIN_LEVEL_MAX, level));
    }

    /**
     * Можно ли подать заявку ({@code direct = false}) или вступить сразу ({@code direct = true}) без приглашения.
     * Приглашённого пускают всегда. Коды: {@code closed}, {@code not_open}, {@code low_level_join}.
     */
    public static String joinDeny(Policy p, boolean direct, int playerLevel, int minLevel, boolean invited) {
        if (invited) return null;
        if (p == Policy.CLOSED) return "closed";
        if (direct && p != Policy.OPEN) return "not_open";
        return playerLevel < clampMinLevel(minLevel) ? "low_level_join" : null;
    }
}
