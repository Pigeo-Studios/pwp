package com.pigeostudios.pwp.warfare.director;

import java.util.Locale;

/**
 * Кого выбрал режиссёр: всех ботов, команду, отряд, одного по имени или того, на кого смотрит. Строка с клиента
 * ({@code ALL}, {@code BLUE}, {@code RED}, {@code SQUAD:BLUE:3}, {@code BOT:Bot_07}, {@code LOOK}) — только
 * идентификатор: кто под ним, решает сервер.
 */
public record DirectorSelect(Kind kind, String team, int squad, String name) {
    public enum Kind {
        ALL,
        TEAM,
        SQUAD,
        BOT,
        LOOK
    }

    public static final DirectorSelect ALL = new DirectorSelect(Kind.ALL, "", 0, "");

    /** null — строка битая. */
    public static DirectorSelect parse(String spec) {
        if (spec == null || spec.length() > 48) return null;
        String[] p = spec.split(":", -1);
        return switch (p[0]) {
            case "ALL" -> p.length == 1 ? ALL : null;
            case "LOOK" -> p.length == 1 ? new DirectorSelect(Kind.LOOK, "", 0, "") : null;
            case "BLUE", "RED" -> p.length == 1 ? new DirectorSelect(Kind.TEAM, p[0], 0, "") : null;
            case "SQUAD" -> {
                if (p.length != 3 || !isTeam(p[1])) yield null;
                try {
                    int id = Integer.parseInt(p[2]);
                    yield id > 0 ? new DirectorSelect(Kind.SQUAD, p[1], id, "") : null;
                } catch (NumberFormatException e) {
                    yield null;
                }
            }
            case "BOT" -> p.length == 2 && validName(p[1]) ? new DirectorSelect(Kind.BOT, "", 0, p[1]) : null;
            default -> null;
        };
    }

    public String spec() {
        return switch (kind) {
            case ALL -> "ALL";
            case LOOK -> "LOOK";
            case TEAM -> team;
            case SQUAD -> "SQUAD:" + team + ":" + squad;
            case BOT -> "BOT:" + name;
        };
    }

    /**
     * Подходит ли бот (для {@link Kind#LOOK} решает вызывающий — тот, на кого смотрит режиссёр).
     *
     * @param squadId номер отряда бота, 0 — без отряда
     */
    public boolean matches(String botName, String botTeam, int squadId) {
        return switch (kind) {
            case ALL -> true;
            case TEAM -> team.equalsIgnoreCase(botTeam);
            case SQUAD -> team.equalsIgnoreCase(botTeam) && squad == squadId;
            case BOT -> name.equalsIgnoreCase(botName);
            case LOOK -> false;
        };
    }

    private static boolean isTeam(String s) {
        return s.equals("BLUE") || s.equals("RED");
    }

    private static boolean validName(String s) {
        return !s.isEmpty() && s.length() <= 16 && s.chars().allMatch(c -> Character.isLetterOrDigit(c) || c == '_');
    }

    /** Имя набора или сцены: буквы, цифры, пробел, «-», «_»; до 32 знаков. null — нельзя. */
    public static String cleanName(String raw) {
        if (raw == null) return null;
        String s = raw.strip();
        if (s.isEmpty() || s.length() > 32) return null;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (!Character.isLetterOrDigit(c) && c != ' ' && c != '-' && c != '_') return null;
        }
        return s;
    }

    /** Имя файла для имени набора/сцены (без регистра, пробел → «_»). */
    public static String fileName(String clean) {
        return clean.toLowerCase(Locale.ROOT).replace(' ', '_') + ".json";
    }
}
