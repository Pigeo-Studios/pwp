package com.pwp.api.social;

import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Правила турниров ({@code docs/SOCIAL_PLAN.md} §3): статусы и переходы, регистрация команд (кланом или сборной по
 * коду), состав. Одни для core и мода. Отказ — код ({@code pwp_core.tournament.deny.<код>}).
 */
public final class TournamentRules {
    public static final int TITLE_MAX = 48;
    public static final int TEAM_NAME_MIN = 3;
    public static final int TEAM_NAME_MAX = 20;
    public static final int MIN_TEAMS = 2;
    /** Состав команды: от {@code teamSize} турнира до {@code teamSize * 2} (запасные). */
    public static final int MIN_TEAM_SIZE = 2;

    public static final int MAX_TEAM_SIZE = 50;
    /** Код сборной: как код пати — 6 знаков без похожих (0/O, 1/I). */
    public static final int CODE_LEN = 6;

    public static final String CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

    public enum Status {
        DRAFT,
        REGISTRATION,
        LOCKED,
        RUNNING,
        FINISHED,
        CANCELLED;

        public static Status of(String s) {
            try {
                return valueOf(s == null ? "" : s.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                return DRAFT;
            }
        }

        public boolean open() {
            return this == REGISTRATION;
        }

        public boolean over() {
            return this == FINISHED || this == CANCELLED;
        }
    }

    /** Команды: клан (капитан — глава/офицер, состав — бойцы клана) или сборная (капитан + код команды). */
    public enum Kind {
        CLAN,
        OPEN;

        public static Kind of(String s) {
            return "clan".equalsIgnoreCase(s) ? CLAN : OPEN;
        }
    }

    private static final Map<Status, Set<Status>> NEXT = Map.of(
            Status.DRAFT, Set.of(Status.REGISTRATION, Status.CANCELLED),
            Status.REGISTRATION, Set.of(Status.LOCKED, Status.DRAFT, Status.CANCELLED),
            Status.LOCKED, Set.of(Status.RUNNING, Status.REGISTRATION, Status.CANCELLED),
            Status.RUNNING, Set.of(Status.FINISHED, Status.CANCELLED),
            Status.FINISHED, Set.of(),
            Status.CANCELLED, Set.of());

    private TournamentRules() {}

    /** Переход статуса админом: код отказа или null. LOCKED требует ≥ {@link #MIN_TEAMS} полных команд. */
    public static String transitionDeny(Status from, Status to, int readyTeams) {
        if (!NEXT.getOrDefault(from, Set.of()).contains(to)) return "bad_status";
        if (to == Status.LOCKED && readyTeams < MIN_TEAMS) return "few_teams";
        return null;
    }

    /** Название сборной: обрезка, 3–20 букв/цифр/пробел/-/_; иначе null. */
    public static String normalizeTeamName(String raw) {
        if (raw == null) return null;
        String t = raw.trim().replaceAll(" {2,}", " ");
        if (t.length() < TEAM_NAME_MIN || t.length() > TEAM_NAME_MAX) return null;
        for (char c : t.toCharArray()) {
            if (!(Character.isLetterOrDigit(c) || c == ' ' || c == '-' || c == '_')) return null;
        }
        return t;
    }

    /** Код из ввода: пробелы и дефисы убираются, регистр не важен; не код — null. */
    public static String normalizeCode(String raw) {
        if (raw == null) return null;
        StringBuilder b = new StringBuilder();
        for (char c : raw.toUpperCase(Locale.ROOT).toCharArray()) {
            if (c == ' ' || c == '-') continue;
            if (CODE_ALPHABET.indexOf(c) < 0) return null;
            b.append(c);
        }
        return b.length() == CODE_LEN ? b.toString() : null;
    }

    /** Лобби запускает матч пары, когда в лобби не меньше {@link #minToStart} бойцов каждой команды. */
    public static boolean canLaunch(int onlineA, int onlineB, int teamSize) {
        int need = minToStart(teamSize);
        return onlineA >= need && onlineB >= need;
    }

    /**
     * Зарегистрировать команду: регистрация открыта, места есть, игрок ещё не в команде турнира; кланом — только глава
     * или офицер, и клан ещё не заявлен.
     */
    public static String registerDeny(
            Status status,
            Kind kind,
            int teams,
            int maxTeams,
            boolean inTeam,
            ClanRules.Role clanRole,
            boolean clanTaken) {
        if (!status.open()) return "closed";
        if (inTeam) return "already_in_team";
        if (maxTeams > 0 && teams >= maxTeams) return "full";
        if (kind == Kind.CLAN) {
            if (clanRole == null) return "no_clan";
            if (!clanRole.atLeast(ClanRules.Role.OFFICER)) return "not_officer";
            if (clanTaken) return "clan_registered";
        }
        return null;
    }

    /** Вступить в команду: регистрация открыта, не в другой команде, место в составе; кланом — свой клан. */
    public static String joinDeny(Status status, boolean inTeam, int roster, int teamSize, boolean sameClanOrCode) {
        if (!status.open()) return "closed";
        if (inTeam) return "already_in_team";
        if (!sameClanOrCode) return "bad_code";
        if (roster >= maxRoster(teamSize)) return "roster_full";
        return null;
    }

    /** Выйти из команды — только пока открыта регистрация (потом состав заморожен). */
    public static String leaveDeny(Status status) {
        return status.open() ? null : "roster_locked";
    }

    public static int maxRoster(int teamSize) {
        return Math.min(MAX_TEAM_SIZE, Math.max(MIN_TEAM_SIZE, teamSize) * 2);
    }

    /** Команда готова к сетке: в составе не меньше {@code teamSize}. */
    public static boolean ready(int roster, int teamSize) {
        return roster >= Math.max(MIN_TEAM_SIZE, teamSize);
    }

    /** Состав для старта матча: на сервере хотя бы половина нужного состава обеих команд. */
    public static int minToStart(int teamSize) {
        return Math.max(1, Math.max(MIN_TEAM_SIZE, teamSize) / 2);
    }
}
