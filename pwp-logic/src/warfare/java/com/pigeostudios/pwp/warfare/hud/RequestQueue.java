package com.pigeostudios.pwp.warfare.hud;

/**
 * Очередь запросов к игроку с общими клавишами «принять / отклонить» (PageUp / PageDown — решение владельца №5, как в
 * Squad: SQUAD_UI §14, SQUAD_VISIBLE §10). На экране — одна карточка (верх очереди), остальные ждут; клавиша отвечает
 * только верхнему запросу.
 *
 * <p>Порядок — по срочности: запрос артиллерии (командиру — секунды), приглашение в отряд (60 с), вызов на дуэль
 * (лобби, 30 с), голосование за командира, голосование «готовы» за старт боя.
 */
public final class RequestQueue {
    private RequestQueue() {}

    /** Вид запроса; порядок констант — приоритет (первая — срочнее). */
    public enum Kind {
        ART,
        INVITE,
        /** Вызов на дуэль в лобби ({@code DuelService}). */
        DUEL,
        CMD_VOTE,
        START_VOTE
    }

    /**
     * Верхний запрос или null — отвечать нечему.
     *
     * @param art командиру пришёл запрос артиллерии
     * @param invite живое приглашение в отряд
     * @param cmdVote идёт голосование за командира и игрок не кандидат
     * @param startVote идёт голосование «готовы» за досрочный старт
     */
    public static Kind top(boolean art, boolean invite, boolean cmdVote, boolean startVote) {
        return top(art, invite, false, cmdVote, startVote);
    }

    /** То же с вызовом на дуэль ({@code duel}: пришёл живой вызов). */
    public static Kind top(boolean art, boolean invite, boolean duel, boolean cmdVote, boolean startVote) {
        if (art) return Kind.ART;
        if (invite) return Kind.INVITE;
        if (duel) return Kind.DUEL;
        if (cmdVote) return Kind.CMD_VOTE;
        if (startVote) return Kind.START_VOTE;
        return null;
    }

    /** Сколько запросов ждут за верхним (для подписи «ещё N»). */
    public static int waiting(boolean art, boolean invite, boolean cmdVote, boolean startVote) {
        return waiting(art, invite, false, cmdVote, startVote);
    }

    public static int waiting(boolean art, boolean invite, boolean duel, boolean cmdVote, boolean startVote) {
        int n = (art ? 1 : 0) + (invite ? 1 : 0) + (duel ? 1 : 0) + (cmdVote ? 1 : 0) + (startVote ? 1 : 0);
        return Math.max(0, n - 1);
    }
}
