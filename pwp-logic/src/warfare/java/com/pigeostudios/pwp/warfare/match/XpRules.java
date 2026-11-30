package com.pigeostudios.pwp.warfare.match;

import java.util.EnumMap;
import java.util.Map;

/**
 * XP за вклад (этап 4 ROADMAP «Честный вклад»): весь баланс XP — здесь, с тестом {@code XpRulesTest}.
 *
 * <ul>
 *   <li>событие (убийство, подъём, захват, подвоз, лечение, стройка) — {@link #XP_PER_POINT} XP за очко
 *       {@link ScoreRules}: «+XP» на экране — те же очки табло, умноженные на одно число;
 *   <li>матч — {@link #matchXp}: очки × {@link #XP_PER_POINT} + минуты в матче + победа/поражение.
 * </ul>
 *
 * Кривая уровней core (уровень N → N × 1000 XP) рассчитана на ~800 XP за матч 20–30 минут: поэтому XP = очки × 5, а
 * не очки один к одному (тогда уровень шёл бы в 4–5 раз медленнее). Coins по-прежнему считает core
 * ({@code reward_config}), здесь — только запасной расчёт на случай, когда core не ответил.
 */
public final class XpRules {
    /** XP за одно очко {@link ScoreRules}. */
    public static final int XP_PER_POINT = 5;

    /** XP за минуту в матче (присутствие; AFK кикает {@code AfkTicker}). */
    public static final int XP_PER_MINUTE = 4;

    /** Потолок минут для {@link #XP_PER_MINUTE}: затянутый матч не множит базу бесконечно. */
    public static final int MAX_MINUTES = 60;

    public static final int WIN_XP = 100;
    public static final int LOSS_XP = 50;

    /** Лечение копится и показывается одной плашкой не чаще, чем раз в столько тиков (5 с). */
    public static final int HEAL_TOAST_TICKS = 100;

    private XpRules() {}

    /** XP за {@code points} очков события; отрицательные (тимкилл) — 0: «−XP» не показываем. */
    public static long eventXp(int points) {
        return Math.max(0, points) * (long) XP_PER_POINT;
    }

    /** XP за матч: очки (не меньше 0) × {@link #XP_PER_POINT} + минуты (до {@link #MAX_MINUTES}) + исход. */
    public static long matchXp(int score, int minutes, boolean won) {
        int m = Math.max(0, Math.min(MAX_MINUTES, minutes));
        return eventXp(score) + (long) m * XP_PER_MINUTE + (won ? WIN_XP : LOSS_XP);
    }

    /** Запасные Coins, если core не посчитал награду: половина очков + за исход (как прежний расчёт по порядку). */
    public static long fallbackCoins(int score, boolean won) {
        return Math.max(0, score) / 2 + (won ? 50 : 20);
    }

    /**
     * Что уже показано игроку во «+XP» по каждой категории. Плашка — только прирост очков сверх показанного: снятые
     * очки (разобрал свою постройку) и тимкиллы плашку не дают, а повторная постройка на том же счёте не покажет
     * «+XP» второй раз.
     */
    public static final class Feed {
        private final Map<ScoreRules.Category, Integer> shown = new EnumMap<>(ScoreRules.Category.class);

        /** Прирост очков категории для плашки (0 — показывать нечего); запоминает показанное. */
        public int take(ScoreRules.Category c, double counter) {
            int now = ScoreRules.points(c, counter);
            int was = shown.getOrDefault(c, 0);
            if (now <= was) return 0;
            shown.put(c, now);
            return now - was;
        }
    }
}
