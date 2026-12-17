package com.pigeostudios.pwp.movement;

/**
 * Кулдаун прыжка с бега на сервере: клиенту не доверяем, но и честного не наказываем. Клиент считает кулдаун по
 * настенным миллисекундам — сервер тоже (не тики: при TPS ниже 20 тики отстают, и честный прыжок попадал бы «в
 * кулдаун»), с запасом {@link #SLACK_MS} на сетевую задержку. Одно нарушение прощается (подброс взрывом или
 * отбрасыванием сервер тоже видит как «прыжок»), наказание — со второго нарушения подряд; прыжок вне кулдауна
 * обнуляет счёт. Один объект — один игрок; только серверный поток.
 */
public final class SprintJumpGuard {
    /** Запас на задержку пакетов движения: прыжок раньше метки не больше чем на столько — не нарушение. */
    public static final long SLACK_MS = 250;

    /** Сколько нарушений подряд — наказание. */
    public static final int STRIKES_TO_PUNISH = 2;

    private long untilMs = Long.MIN_VALUE;
    private int strikes;

    /**
     * Прыжок с бега в момент {@code nowMs} при кулдауне {@code cooldownMs}. true — наказать (погасить бег, замедлить);
     * наказанный прыжок метку не продлевает, прощённое нарушение — продлевает (как прыжок у клиента).
     */
    public boolean onJump(long nowMs, long cooldownMs) {
        if (untilMs != Long.MIN_VALUE && nowMs < untilMs - SLACK_MS) {
            strikes = Math.min(strikes + 1, STRIKES_TO_PUNISH);
            if (strikes >= STRIKES_TO_PUNISH) return true;
        } else {
            strikes = 0;
        }
        untilMs = nowMs + cooldownMs;
        return false;
    }
}
