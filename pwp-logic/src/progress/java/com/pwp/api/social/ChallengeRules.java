package com.pwp.api.social;

import java.util.Locale;

/**
 * Вызов клан на клан ({@code docs/SOCIAL_PLAN.md} §6.3): кто может вызвать и ответить, срок ответа, когда начинать.
 * Принятый вызов — турнир на две команды (core {@code ClanChallenges}); итог — рейтинг Elo ({@link ClanLevels#eloGain}).
 * Отказ — код, ключ lang мода {@code pwp_core.clan.deny.<код>}.
 */
public final class ChallengeRules {
    private ChallengeRules() {}

    /** Состояние вызова. */
    public enum State {
        PENDING,
        ACCEPTED,
        DECLINED,
        EXPIRED,
        CANCELLED,
        DONE;

        public static State of(String s) {
            try {
                return valueOf(s == null ? "" : s.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                return CANCELLED;
            }
        }

        /** Ещё занимает клан (новый вызов нельзя). */
        public boolean active() {
            return this == PENDING || this == ACCEPTED;
        }
    }

    /** Размер состава вызова: в пределах турнира. */
    public static int teamSize(int raw) {
        return Math.max(TournamentRules.MIN_TEAM_SIZE, Math.min(TournamentRules.MAX_TEAM_SIZE, raw));
    }

    /**
     * Вызвать: вызовы включены, вызывающий — офицер или глава, не свой клан, ни у кого из двоих нет активного вызова.
     */
    public static String createDeny(
            boolean enabled,
            ClanRules.Role actor,
            long ownClan,
            long targetClan,
            boolean ownActive,
            boolean targetActive) {
        if (!enabled) return "challenges_off";
        if (ownClan == 0 || actor == null) return "not_member";
        if (!actor.atLeast(ClanRules.Role.OFFICER)) return "no_rights";
        if (targetClan == 0) return "no_clan";
        if (targetClan == ownClan) return "self_challenge";
        if (ownActive) return "challenge_active";
        if (targetActive) return "target_busy";
        return null;
    }

    /**
     * Меняет ли вызов рейтинг Elo: только первый завершённый вызов пары кланов за неделю
     * ({@code docs/QUESTS_CLANS_SEASONS_PLAN.md} §4.4) — на малом онлайне одна пара может вызывать друг друга снова и
     * снова, а поддавками накручивать рейтинг. Повторный вызов даёт опыт, но не рейтинг.
     *
     * @param ratedThisWeek сколько вызовов этой пары уже изменили рейтинг на этой неделе
     */
    public static boolean rated(int ratedThisWeek) {
        return ratedThisWeek <= 0;
    }

    /** Истёк ли вызов без ответа. */
    public static boolean expired(State state, long createdAt, long now, long ttlMs) {
        return state == State.PENDING && now - createdAt >= ttlMs;
    }

    /**
     * Ответить: принять/отклонить — офицер вызванного клана; отозвать — офицер вызвавшего. Вызов ждёт ответа и не
     * истёк.
     *
     * @param side 1 — игрок из вызванного клана, -1 — из вызвавшего, 0 — чужой
     */
    public static String answerDeny(State state, boolean expired, int side, ClanRules.Role actor, boolean accept) {
        if (state != State.PENDING || expired) return "challenge_gone";
        if (side == 0 || actor == null) return "no_rights";
        if (!actor.atLeast(ClanRules.Role.OFFICER)) return "no_rights";
        if (side < 0 && accept) return "no_rights"; // свой вызов не принимают, только отзывают
        return null;
    }

    /** «Начать»: офицер любого из двух кланов, вызов принят, в обеих командах набран минимум. */
    public static String startDeny(State state, boolean member, ClanRules.Role actor, int readyTeams) {
        if (state != State.ACCEPTED) return "challenge_gone";
        if (!member || actor == null || !actor.atLeast(ClanRules.Role.OFFICER)) return "no_rights";
        if (readyTeams < 2) return "few_teams";
        return null;
    }
}
