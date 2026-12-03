package com.pigeostudios.pwp.warfare.match;

/**
 * Запросы артиллерии лидеров отрядов: у каждого отряда свой, командир отвечает на самый старый. Повторный запрос
 * того же отряда заменяет прежний (новая точка), но не чаще {@link #REPEAT_TICKS}.
 */
public final class ArtyRequests {
    private ArtyRequests() {}

    /** Сколько запрос ждёт ответа командира, тиков (10 минут). */
    public static final int LIFE_TICKS = 20 * 600;
    /** Не чаще одного запроса отряда за это время, тиков. */
    public static final int REPEAT_TICKS = 20 * 30;

    /** Через сколько секунд отряд может запросить снова; {@code ticksLeft} — остаток прежнего запроса (0 — нет). */
    public static int repeatWaitSeconds(int ticksLeft) {
        if (ticksLeft <= 0) return 0;
        int wait = REPEAT_TICKS - (LIFE_TICKS - ticksLeft);
        return wait <= 0 ? 0 : (wait + 19) / 20;
    }
}
