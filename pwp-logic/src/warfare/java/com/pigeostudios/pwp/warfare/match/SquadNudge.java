package com.pigeostudios.pwp.warfare.match;

import java.util.HashMap;
import java.util.Map;

/**
 * Подсказка бойцу без отряда (как в Squad: «одиночки» мешают командной игре): в бою без отряда дольше {@link
 * #DELAY_TICKS} — напоминание «вступите в отряд», затем не чаще раза в {@link #REPEAT_TICKS}. Без кика. Вне боя
 * (предстарт, пауза-не-бой, наблюдатель) и в отряде — счёт сначала. Часы — тики матча без пауз.
 */
public final class SquadNudge {
    /** Без отряда в бою до первой подсказки: 150 с. */
    public static final long DELAY_TICKS = 150L * 20L;

    /** Повтор подсказки: 2 мин. */
    public static final long REPEAT_TICKS = 120L * 20L;

    private static final long NEVER = Long.MIN_VALUE;

    /** id игрока → {с какого тика без отряда, когда последняя подсказка}. */
    private final Map<String, long[]> state = new HashMap<>();

    /**
     * Отметить игрока на этом тике. {@code squadless} — в бою, в команде и без отряда; false — счёт сброшен.
     *
     * @return true — пора показать подсказку
     */
    public boolean update(String id, boolean squadless, long now) {
        if (!squadless) {
            state.remove(id);
            return false;
        }
        long[] s = state.computeIfAbsent(id, k -> new long[] {now, NEVER});
        if (now < s[0]) {
            // часы матча пошли заново (новый бой) — отсчёт с нуля
            s[0] = now;
            s[1] = NEVER;
        }
        if (now - s[0] < DELAY_TICKS) return false;
        if (s[1] != NEVER && now - s[1] < REPEAT_TICKS) return false;
        s[1] = now;
        return true;
    }

    /** Игрок вышел. */
    public void forget(String id) {
        state.remove(id);
    }

    /** Новый бой. */
    public void clear() {
        state.clear();
    }

    /** Для проверок: сколько игроков в учёте. */
    public int tracked() {
        return state.size();
    }
}
