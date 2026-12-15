package com.pwp.api.lobby;

/**
 * Длительности голосований лобби (этап 3 ROADMAP «быстрый старт»): карта 60 с, режим 30 с, стороны 30 с —
 * от входа в лобби до боя около двух минут (прежде 300 + 120 + 120 с). Голосовать не за что (одна карта,
 * один режим) — фаза пропускается; проголосовали все — конец досрочно ({@link VoteEarlyEnd}). Таймер — в меню
 * лобби и в HUD, в чат не пишется.
 */
public final class VotePhases {
    public static final int MAP_SECONDS = 60;
    public static final int MODE_SECONDS = 30;
    public static final int FACTION_SECONDS = 30;

    /** Проголосовали 90% лобби — до конца карты остаётся столько секунд (если оставалось больше). */
    public static final int ACCELERATED_SECONDS = 15;

    private VotePhases() {}

    /** Ускорить голосование за карту: 90% проголосовали и осталось больше {@link #ACCELERATED_SECONDS}. */
    public static boolean accelerate(int voted, int online, int remaining) {
        return online > 0 && voted * 10 >= online * 9 && remaining > ACCELERATED_SECONDS;
    }
}
