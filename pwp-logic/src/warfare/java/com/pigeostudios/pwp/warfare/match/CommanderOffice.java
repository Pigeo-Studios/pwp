package com.pigeostudios.pwp.warfare.match;

/**
 * Строка командира как у Squad (UI_BEHAVIOR_GAPS Q4): лидер отряда без командира в команде — «Стать командиром»
 * ({@code VOLUNTEER}); идёт его выдвижение — «Снять кандидатуру»; он командир (лидер командного отряда) — «Сложить
 * полномочия» ({@code RESIGN}). Отказы сервера — с причиной (ключи lang).
 */
public final class CommanderOffice {
    private CommanderOffice() {}

    public enum Button {
        NONE,
        VOLUNTEER,
        WITHDRAW,
        RESIGN
    }

    /**
     * Подпись кнопки — не длиннее 11 знаков: кнопка занимает не больше половины строки колонки K (живая проба 03.12,
     * 1600x900, GUI 3: «В командиры» влезает, «Снять канди…» и «Сложить полн…» — нет). Проверка — тест по lang.
     */
    public static final int MAX_BUTTON_CHARS = 11;

    /** Начало строки «Выборы: ник» до ника — не длиннее 8 знаков: ник уходит на вторую строку целиком. */
    public static final int MAX_VOTE_PREFIX_CHARS = 8;

    public static final String DENY_NOT_COMMANDER = "pwp_ui_game.cmd.deny.not_commander";
    public static final String DENY_NO_VOTE = "pwp_ui_game.cmd.deny.no_vote";
    public static final String DENY_NOT_CANDIDATE = "pwp_ui_game.cmd.deny.not_candidate";

    /**
     * @param leader я лидер отряда
     * @param mySquadId id моего отряда (-1 — без отряда)
     * @param cmdId id командного отряда команды (-1 — командира нет)
     * @param voteActive идёт выдвижение командира
     * @param candidateIsMe кандидат — я
     */
    public static Button button(boolean leader, int mySquadId, int cmdId, boolean voteActive, boolean candidateIsMe) {
        if (cmdId != -1) return leader && mySquadId == cmdId ? Button.RESIGN : Button.NONE;
        if (voteActive) return candidateIsMe ? Button.WITHDRAW : Button.NONE;
        return leader ? Button.VOLUNTEER : Button.NONE;
    }

    /** Сложить полномочия может только командир (лидер командного отряда); null — можно. */
    public static String resignDeny(boolean leader, int mySquadId, int cmdId) {
        return cmdId != -1 && leader && mySquadId == cmdId ? null : DENY_NOT_COMMANDER;
    }

    /** Снять кандидатуру — только свою и пока выдвижение идёт; null — можно. */
    public static String withdrawDeny(boolean voteActive, boolean candidateIsMe) {
        if (!voteActive) return DENY_NO_VOTE;
        return candidateIsMe ? null : DENY_NOT_CANDIDATE;
    }
}
