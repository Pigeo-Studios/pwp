package com.pigeostudios.pwp.warfare.match;

/**
 * Клиентские часы без пауз матча (миллисекунды): идут как настенные, но стоят, пока сервер сообщает паузу.
 * По ним клиент считает отсчёт деплоя — сервер считает ожидание по {@link PauseClock}, и экран не должен
 * разрешать кнопку раньше. В памяти; сбрасывается при выходе с сервера.
 */
public final class ClientPauseClock {
    private long pausedMillis;
    private long pauseSince = -1L;

    /** Состояние паузы из синка сервера; повтор того же состояния ничего не меняет. */
    public void update(boolean paused, long wallMillis) {
        if (paused) {
            if (pauseSince < 0) pauseSince = wallMillis;
        } else if (pauseSince >= 0) {
            pausedMillis += Math.max(0L, wallMillis - pauseSince);
            pauseSince = -1L;
        }
    }

    /** Время без пауз для настенного момента: на паузе не растёт. */
    public long now(long wallMillis) {
        long inPause = pauseSince >= 0 ? Math.max(0L, wallMillis - pauseSince) : 0L;
        return wallMillis - pausedMillis - inPause;
    }

    public boolean isPaused() {
        return pauseSince >= 0;
    }

    /** Забыть всё (выход с сервера, вход на другой). */
    public void reset() {
        pausedMillis = 0L;
        pauseSince = -1L;
    }
}
