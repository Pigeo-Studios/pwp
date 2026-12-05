package com.pwp.api.lobby;

/**
 * Сроки остановки матч-сервера: экран итогов, перенос в лобби, halt и сколько лобби ждёт до принудительного убийства.
 *
 * <p>Матч по сигналу {@code stop.signal} сначала показывает итоги ({@link #END_SCREEN_SECONDS}) и лишь потом
 * останавливается. Ожидание лобби было ровно 30 с — тот же срок, что и экран итогов, — поэтому матч с идущим боем лобби
 * убивало всегда: {@code onServerStopping} не отрабатывал и боты не возвращались.
 */
public final class MatchStopTiming {
    /** Экран итогов матча до переноса всех в лобби, с. */
    public static final int END_SCREEN_SECONDS = 30;
    /** После переноса до halt, тиков. */
    public static final int HALT_AFTER_TRANSFER_TICKS = 40;
    /** Как часто матч смотрит на {@code stop.signal}, тиков. */
    public static final int SIGNAL_POLL_TICKS = 20;
    /** Запас на запись итогов в core, сохранение мира и выход процесса (слабый сервер, мало памяти), с. */
    public static final int SAVE_MARGIN_SECONDS = 60;

    private MatchStopTiming() {}

    /** Сколько лобби ждёт штатной остановки матча после {@code stop.signal}, прежде чем убить процесс, мс. */
    public static long lobbyKillAfterMs() {
        int ticks = SIGNAL_POLL_TICKS + HALT_AFTER_TRANSFER_TICKS;
        return (END_SCREEN_SECONDS + ticks / 20 + SAVE_MARGIN_SECONDS) * 1000L;
    }
}
