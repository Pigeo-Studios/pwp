package com.pwp.api.match;

/**
 * Конец разминки: набралось {@link Seeding#WARMUP_BELOW} игроков — играют ещё {@link #MINUTES} мин с уведомлениями,
 * потом все в лобби за настоящим боем. Отсчёт идёт только в бою (шестой зашёл в ожидании старта — начнётся с GO).
 * Игроков снова меньше порога — отсчёт отменяется (лобби всё равно выбрало бы разминку), следующий начнётся заново.
 * Пауза матча (админ, праздничное перемирие) отсчёт останавливает: конец сдвигается на время паузы.
 *
 * <p>Тики — {@code GameClock.serverTicks}; состояние в памяти матч-сервера.
 */
public final class WarmupCountdown {
    public static final int MINUTES = 5;
    public static final int SECONDS = MINUTES * 60;

    /** За сколько секунд до конца напоминать (по убыванию). */
    private static final int[] REMIND_AT = {60, 10};

    public enum Event {
        NONE,
        STARTED,
        REMINDER,
        CANCELLED,
        FINISHED
    }

    public record Step(Event event, int secondsLeft) {}

    private static final Step NOTHING = new Step(Event.NONE, 0);

    private long endsAt = -1;
    private int reminded;
    private boolean finished;
    private long lastTick = -1;

    /**
     * @param battle матч в бою (после GO)
     * @param enough игроков хватает на настоящий бой ({@link Seeding#warmupOver})
     */
    public Step step(long nowTicks, boolean battle, boolean enough) {
        return step(nowTicks, battle, enough, false);
    }

    /** @param paused матч на паузе: отсчёт стоит, конец сдвигается на прошедшие тики */
    public Step step(long nowTicks, boolean battle, boolean enough, boolean paused) {
        long prev = lastTick;
        lastTick = nowTicks;
        if (finished) return NOTHING;
        if (paused && battle) {
            if (endsAt >= 0 && prev >= 0) endsAt += Math.max(0, nowTicks - prev);
            return NOTHING;
        }
        if (!battle) {
            endsAt = -1;
            return NOTHING;
        }
        if (!enough) {
            if (endsAt < 0) return NOTHING;
            endsAt = -1;
            return new Step(Event.CANCELLED, 0);
        }
        if (endsAt < 0) {
            endsAt = nowTicks + SECONDS * 20L;
            reminded = 0;
            return new Step(Event.STARTED, SECONDS);
        }
        int left = (int) Math.max(0, (endsAt - nowTicks + 19) / 20);
        if (left == 0) {
            finished = true;
            return new Step(Event.FINISHED, 0);
        }
        if (reminded < REMIND_AT.length && left <= REMIND_AT[reminded]) {
            reminded++;
            return new Step(Event.REMINDER, left);
        }
        return NOTHING;
    }

    /** «5:00», «0:10» — для сообщений. */
    public static String clock(int seconds) {
        int s = Math.max(0, seconds);
        return s / 60 + ":" + (s % 60 < 10 ? "0" : "") + s % 60;
    }
}
