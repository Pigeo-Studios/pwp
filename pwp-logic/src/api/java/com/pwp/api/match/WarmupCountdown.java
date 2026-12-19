package com.pwp.api.match;

/**
 * Конец разминки: набралось {@link Seeding#WARMUP_BELOW} игроков — играют ещё немного с уведомлениями, потом все в
 * лобби за настоящим боем. Хвост зависит от онлайна ({@link #secondsFor}): 6–7 — {@link #MINUTES} мин, 8–11 — 2 мин,
 * 12+ — 1 мин; зашли ещё люди посреди отсчёта — он только сокращается (событие {@link Event#SHORTENED}), не
 * удлиняется. Отсчёт идёт только в бою (шестой зашёл в ожидании старта — начнётся с GO). Игроков снова меньше порога —
 * отсчёт отменяется (лобби всё равно выбрало бы разминку), следующий начнётся заново. Пауза матча (админ, праздничное
 * перемирие) отсчёт останавливает: конец сдвигается на время паузы.
 *
 * <p>Тики — {@code GameClock.serverTicks}; состояние в памяти матч-сервера.
 */
public final class WarmupCountdown {
    /** Самый длинный хвост разминки (минимум игроков на бой). */
    public static final int MINUTES = 3;

    public static final int SECONDS = MINUTES * 60;

    /** С этого онлайна хвост — 2 мин. */
    public static final int MID_FROM = 8;
    /** С этого онлайна хвост — 1 мин: игроков на полноценный бой, тянуть незачем. */
    public static final int FULL_FROM = 12;

    /** За сколько секунд до конца напоминать (по убыванию). */
    private static final int[] REMIND_AT = {60, 10};

    public enum Event {
        NONE,
        STARTED,
        /** Зашли ещё игроки — конец ближе; {@code secondsLeft} — новый остаток. */
        SHORTENED,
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

    /** Сколько ещё играть разминку при таком онлайне (онлайн ниже порога — тоже {@link #SECONDS}). */
    public static int secondsFor(int online) {
        if (online >= FULL_FROM) return 60;
        if (online >= MID_FROM) return 120;
        return SECONDS;
    }

    /**
     * @param battle матч в бою (после GO)
     * @param online игроков на матче (боты занимают слоты — считаются)
     */
    public Step step(long nowTicks, boolean battle, int online) {
        return step(nowTicks, battle, online, false);
    }

    /** @param paused матч на паузе: отсчёт стоит, конец сдвигается на прошедшие тики */
    public Step step(long nowTicks, boolean battle, int online, boolean paused) {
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
        if (online < Seeding.WARMUP_BELOW) {
            if (endsAt < 0) return NOTHING;
            endsAt = -1;
            return new Step(Event.CANCELLED, 0);
        }
        int want = secondsFor(online);
        if (endsAt < 0) {
            endsAt = nowTicks + want * 20L;
            reminded = 0;
            skipRemindersAbove(want);
            return new Step(Event.STARTED, want);
        }
        int left = secondsLeft(nowTicks);
        if (left == 0) {
            finished = true;
            return new Step(Event.FINISHED, 0);
        }
        // зашли ещё — конец ближе (заметно: хотя бы на 15 с), напоминания, которые уже «перепрыгнули», не нужны
        if (want + 15 <= left) {
            endsAt = nowTicks + want * 20L;
            skipRemindersAbove(want);
            return new Step(Event.SHORTENED, want);
        }
        if (reminded < REMIND_AT.length && left <= REMIND_AT[reminded]) {
            reminded++;
            return new Step(Event.REMINDER, left);
        }
        return NOTHING;
    }

    private int secondsLeft(long nowTicks) {
        return (int) Math.max(0, (endsAt - nowTicks + 19) / 20);
    }

    /** Остаток уже объявлен — напоминания «за N с» с N ≥ остатка пропустить. */
    private void skipRemindersAbove(int left) {
        while (reminded < REMIND_AT.length && REMIND_AT[reminded] >= left) reminded++;
    }

    /** «5:00», «0:10» — для сообщений. */
    public static String clock(int seconds) {
        int s = Math.max(0, seconds);
        return s / 60 + ":" + (s % 60 < 10 ? "0" : "") + s % 60;
    }
}
