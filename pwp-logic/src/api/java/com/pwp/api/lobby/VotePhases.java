package com.pwp.api.lobby;

import java.util.List;

/**
 * Длительности голосований лобби (этап 3 ROADMAP «быстрый старт»): карта 60 с, режим 30 с, стороны 30 с —
 * от входа в лобби до боя около двух минут (прежде 300 + 120 + 120 с). Голосовать не за что (одна карта,
 * один режим) — фаза пропускается; проголосовали все — конец досрочно ({@link VoteEarlyEnd}).
 */
public final class VotePhases {
    public static final int MAP_SECONDS = 60;
    public static final int MODE_SECONDS = 30;
    public static final int FACTION_SECONDS = 30;

    /** Проголосовали 90% лобби — до конца карты остаётся столько секунд (если оставалось больше). */
    public static final int ACCELERATED_SECONDS = 15;

    private VotePhases() {}

    /**
     * Объявлять ли в чат «голосование закончится через N с»: только за 60 и 30 с. Таймер всегда виден в меню лобби и
     * в HUD; раньше чат забивали «10с, 5с, 4с, 3с…» (FINDINGS этапа 5 беты).
     */
    public static boolean announceRemaining(int remaining) {
        return remaining == 60 || remaining == 30;
    }

    /** Ускорить голосование за карту: 90% проголосовали и осталось больше {@link #ACCELERATED_SECONDS}. */
    public static boolean accelerate(int voted, int online, int remaining) {
        return online > 0 && voted * 10 >= online * 9 && remaining > ACCELERATED_SECONDS;
    }

    /**
     * Победитель голосования за режим: больше всего голосов, иначе (нет голосов) — первый из предложенных
     * (раньше — всегда AAS, даже когда его не предлагали: сидинг «Плацдарм» без голосов давал AAS).
     */
    public static String modeWinner(java.util.Map<String, Integer> counts, List<String> offered) {
        String best = null;
        int bestVotes = 0;
        for (String m : offered) {
            int v = counts.getOrDefault(m, 0);
            if (v > bestVotes) {
                best = m;
                bestVotes = v;
            }
        }
        if (best != null) return best;
        return offered.isEmpty() ? "aas" : offered.get(0);
    }
}
