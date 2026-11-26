package com.pwp.api.lobby;

/**
 * Досрочный конец голосования лобби (карта, режим, стороны): проголосовали все игроки лобби — ждать таймер
 * незачем. Короткая пауза после последнего голоса оставляет время передумать.
 */
public final class VoteEarlyEnd {
    /** Пауза после последнего голоса, мс. */
    public static final long GRACE_MS = 3000;

    private VoteEarlyEnd() {}

    /**
     * @param voted сколько игроков проголосовало
     * @param online сколько игроков в лобби
     * @param lastVoteAt время последнего голоса (мс), 0 — голосов не было
     */
    public static boolean shouldEnd(int voted, int online, long lastVoteAt, long now) {
        return online > 0 && voted >= online && lastVoteAt > 0 && now - lastVoteAt >= GRACE_MS;
    }
}
