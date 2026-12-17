package com.pigeostudios.pwp.warfare.server;

/**
 * Возврат людей в лобби после матча — правило шагов и сроков (сервер — {@code MatchShutdown}). Матч-сервер не
 * закрывается, пока на нём есть люди и переброс ещё может удаться: перед перебросом проверяет, отвечает ли лобби;
 * лобби молчит — ждёт и повторяет каждые {@link #RETRY_SECONDS}, игроку пишет причину и срок; кто после переброса
 * всё ещё на матче — получает переброс повторно (до {@link #MAX_TRANSFERS} раз; счёт у каждого свой: вошедший посреди
 * возврата получает свои перебросы, а не кик по чужому счёту). Верхний предел ожидания — {@link #MAX_WAIT_SECONDS} с
 * первой проверки, потом оставшихся кикают с понятной причиной ({@link #kickKey}) и сервер останавливается.
 *
 * <p>Раньше переброс шёл вслепую по таймеру: лежащее лобби — клиент сам отключался от матча и получал «не удалось
 * подключиться», а через 2 с halt выкидывал оставшихся без объяснений.
 */
public final class LobbyReturn {
    public static final int TICKS_PER_SECOND = 20;
    /** Пауза между проверками недоступного лобби, с. */
    public static final int RETRY_SECONDS = 10;
    /** Сколько всего ждать лобби с первой проверки, прежде чем закрыть матч, с (рестарт лобби укладывается). */
    public static final int MAX_WAIT_SECONDS = 120;
    /** Сколько раз слать переброс тем, кто после него всё ещё на матче. */
    public static final int MAX_TRANSFERS = 3;
    /** Таймаут проверки одного адреса лобби, мс (проверка — в фоне, не на главном потоке). */
    public static final int PROBE_TIMEOUT_MS = 2000;
    /**
     * Адрес проверки «лобби живо» с машины матча: матчи запускает само лобби на своей машине ({@code ServerManager}),
     * loopback доходит до него без NAT. Это не адрес переброса — его по-прежнему даёт {@code TransferHosts}.
     */
    public static final String LOOPBACK = "127.0.0.1";
    /** Кик: лобби не отвечает (последняя проверка не прошла). */
    public static final String KICK_LOBBY_UNAVAILABLE = "pwpwarfare.match.lobby_unavailable_kick";
    /** Кик: лобби отвечает, но переброс не увёл игрока (его перебросы кончились или вышел срок). */
    public static final String KICK_NOT_MOVED = "pwpwarfare.match.lobby_not_moved_kick";

    /** Шаг возврата. */
    public enum Step {
        /** Людей на матче нет — остановить сервер. */
        HALT,
        /** Предел исчерпан — кикнуть оставшихся с причиной, затем остановить. */
        KICK,
        /** Спросить, отвечает ли лобби. */
        PROBE,
        /** Лобби отвечает — перебросить всех. */
        TRANSFER,
        /** Лобби молчит — ждать и повторить. */
        WAIT
    }

    private LobbyReturn() {}

    public static int maxWaitTicks() {
        return MAX_WAIT_SECONDS * TICKS_PER_SECOND;
    }

    /**
     * Что делать на очередной проверке, до вопроса лобби.
     *
     * @param people люди на матче (без болванчиков)
     * @param elapsedTicks тиков с первой проверки
     * @param fewestTransfers наименьшее число перебросов среди людей на матче (вошедшему после начала возврата — 0):
     *     пока хоть у кого-то перебросы не кончились, лобби проверяют дальше
     */
    public static Step beforeProbe(int people, long elapsedTicks, int fewestTransfers) {
        if (people <= 0) return Step.HALT;
        if (exhausted(fewestTransfers) || elapsedTicks >= maxWaitTicks()) return Step.KICK;
        return Step.PROBE;
    }

    /** Перебросы игрока кончились: он всё ещё здесь после {@link #MAX_TRANSFERS} — кик ({@link #KICK_NOT_MOVED}). */
    public static boolean exhausted(int transfers) {
        return transfers >= MAX_TRANSFERS;
    }

    /**
     * Причина кика (ключ lang): последняя проверка лобби прошла — лобби живо, игрока не увёл переброс; не прошла (или
     * не было ни одной) — лобби недоступно.
     */
    public static String kickKey(boolean lobbyAnswered) {
        return lobbyAnswered ? KICK_NOT_MOVED : KICK_LOBBY_UNAVAILABLE;
    }

    /** Ответ проверки: лобби отвечает — переброс, нет — ждать. */
    public static Step afterProbe(boolean lobbyReachable) {
        return lobbyReachable ? Step.TRANSFER : Step.WAIT;
    }

    /**
     * Через сколько тиков следующая проверка. После переброса — через {@code afterTransferTicks} (клиентам на переход;
     * не урезается пределом: переброс у самого предела всё равно получает своё время). После «ждать» — через
     * {@link #RETRY_SECONDS}, но не позже предела ожидания.
     */
    public static int nextCheckTicks(Step step, long elapsedTicks, int afterTransferTicks) {
        if (step == Step.TRANSFER) return Math.max(1, afterTransferTicks);
        long left = maxWaitTicks() - elapsedTicks;
        return (int) Math.max(1, Math.min(RETRY_SECONDS * TICKS_PER_SECOND, left));
    }

    /** Тики → целые секунды для текста игроку (вверх: «через 1 с», а не «через 0 с»). */
    public static int secondsCeil(long ticks) {
        if (ticks <= 0) return 0;
        return (int) ((ticks + TICKS_PER_SECOND - 1) / TICKS_PER_SECOND);
    }

    /** Сколько секунд осталось до предела ожидания (для первой строки «ждём лобби до N с»). */
    public static int secondsUntilGiveUp(long elapsedTicks) {
        return secondsCeil(maxWaitTicks() - elapsedTicks);
    }
}
