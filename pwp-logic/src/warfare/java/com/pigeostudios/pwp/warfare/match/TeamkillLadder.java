package com.pigeostudios.pwp.warfare.match;

/**
 * Лестница наказаний за тимкилл внутри матча (этап 10 ROADMAP): 1+ — предупреждение, {@code restrictAt}+ — 5 минут
 * без выхода из мейна и жалоба модераторам, {@code topAt} ({@code teamkillSpectatorThreshold}) — временный бан при
 * {@code banMinutes > 0}, иначе исключение из матча до его конца.
 *
 * <p>В наблюдатели не переводим (решение владельца 07.12): наблюдатель видит всю карту и может сливать её своим.
 */
public final class TeamkillLadder {
    public enum Step {
        WARN,
        RESTRICT,
        /** Исключён из матча: кик, обратно в этот матч не пускают. */
        KICK,
        BAN
    }

    public static final int RESTRICT_AT = 5;

    private TeamkillLadder() {}

    public static Step step(int teamKills, int topAt, int banMinutes) {
        int top = Math.max(RESTRICT_AT + 1, topAt);
        if (teamKills >= top) return banMinutes > 0 ? Step.BAN : Step.KICK;
        if (teamKills >= RESTRICT_AT) return Step.RESTRICT;
        return Step.WARN;
    }

    /**
     * Последнее предупреждение (титр на весь экран): следующий тимкилл — ограничение. Остальные предупреждения — как
     * в Squad, красной строкой: случайный тимкилл бывает у всех.
     */
    public static boolean lastWarning(int teamKills) {
        return teamKills == RESTRICT_AT - 1;
    }

    /** Жалобу модераторам шлём один раз — при первом достижении ступени ограничения. */
    public static boolean autoReport(int teamKills) {
        return teamKills == RESTRICT_AT;
    }
}
