package com.pigeostudios.pwp.warfare.match;

/**
 * Голосование лидеров отрядов за командира (как в Squad). Раньше голосование не проходило никогда, если других лидеров
 * нет (победа требовала хотя бы одного голосующего), а без явного большинства «за» к концу таймера проваливалось —
 * командир в матче фактически не появлялся.
 *
 * <ul>
 *   <li>других лидеров нет — кандидат становится командиром сразу;
 *   <li>большинство «за» — сразу победа, большинство «против» — сразу провал;
 *   <li>по таймеру — победа, если «за» не меньше, чем «против» (молчание не мешает).
 * </ul>
 */
public final class CommanderVote {
    private CommanderVote() {}

    public enum Result {
        PENDING,
        WIN,
        FAIL
    }

    /**
     * @param voters других лидеров отрядов в команде (онлайн)
     * @param yes голосов «за» (онлайн)
     * @param no голосов «против» (онлайн)
     * @param timeUp таймер голосования истёк
     */
    public static Result decide(int voters, long yes, long no, boolean timeUp) {
        if (voters <= 0) return Result.WIN;
        int needed = (int) Math.ceil(voters / 2.0);
        if (yes >= needed && yes > no) return Result.WIN;
        if (no >= needed && no > yes) return Result.FAIL;
        if (timeUp) return yes >= no ? Result.WIN : Result.FAIL;
        return Result.PENDING;
    }
}
