package com.pwp.api.security;

/**
 * Перебор пароля по аккаунту (не только по IP): после {@link #FREE_FAILS} неудач подряд — пауза, которая растёт вдвое
 * с каждой следующей неудачей до {@link #MAX_PAUSE_MS}. Удачный вход обнуляет счёт; давняя неудача забывается через
 * {@link #FORGET_MS}. Core держит состояние в памяти по ключу аккаунта; правило — здесь, одно для всех проверок
 * пароля (вход, смена пароля, привязка Telegram).
 */
public final class LoginLockout {
    private LoginLockout() {}

    /** Неудач подряд без паузы: опечатки не наказываем. */
    public static final int FREE_FAILS = 5;
    /** Первая пауза. */
    public static final long FIRST_PAUSE_MS = 30_000L;
    /** Потолок паузы. */
    public static final long MAX_PAUSE_MS = 15 * 60_000L;
    /** Через столько после последней неудачи счёт обнуляется. */
    public static final long FORGET_MS = 60 * 60_000L;

    /** Счёт неудач подряд и время последней. */
    public record State(int fails, long lastFailAt) {
        public static final State NONE = new State(0, 0);

        /** С учётом забывания: давняя неудача — как не было. */
        public State fresh(long now) {
            return fails > 0 && now - lastFailAt >= FORGET_MS ? NONE : this;
        }
    }

    /** Пауза после {@code fails} неудач подряд (0 — можно сразу). */
    public static long pauseMs(int fails) {
        if (fails < FREE_FAILS) return 0;
        int step = Math.min(fails - FREE_FAILS, 10);
        return Math.min(MAX_PAUSE_MS, FIRST_PAUSE_MS << step);
    }

    /** Сколько ещё ждать до следующей попытки (0 — можно). */
    public static long waitMs(State s, long now) {
        State f = s == null ? State.NONE : s.fresh(now);
        long until = f.lastFailAt + pauseMs(f.fails);
        return f.fails == 0 ? 0 : Math.max(0, until - now);
    }

    /** Неудача: счёт +1 (давний счёт — с нуля). */
    public static State fail(State s, long now) {
        State f = s == null ? State.NONE : s.fresh(now);
        return new State(f.fails + 1, now);
    }

    /** Секунды для ответа «попробуйте через N с» (вверх, не меньше 1). */
    public static long waitSeconds(long waitMs) {
        return Math.max(1, (waitMs + 999) / 1000);
    }
}
