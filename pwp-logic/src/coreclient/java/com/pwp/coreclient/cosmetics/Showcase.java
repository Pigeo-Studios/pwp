package com.pwp.coreclient.cosmetics;

import java.util.Comparator;
import java.util.function.Function;
import java.util.function.ToDoubleFunction;

/**
 * Правила витрины «Арсенала» (скины, титулы, нашивки; бывший отдельный «Магазин» — вкладка «Купить»): состояние
 * предмета для игрока, одна главная кнопка по нему, порядок плиток и короткие подписи прогресса. Цены и выдачу не
 * решает — их считает core ({@code CosmeticRules}); здесь только как показать.
 */
public final class Showcase {
    private Showcase() {}

    /** Состояние предмета: от него — бейдж плитки и главная кнопка панели. Порядок = порядок на витрине. */
    public enum State {
        /** Надет — кнопка «Снять». */
        EQUIPPED,
        /** Есть, не надет — «Надеть». */
        OWNED,
        /** Продаётся, Coins хватает (или баланс неизвестен — проверит core) — «Купить за N». */
        AFFORDABLE,
        /** Продаётся, Coins не хватает — «Не хватает N Coins», кнопка неактивна. */
        EXPENSIVE,
        /** Не продаётся и не получен — «Как получить: …». */
        LOCKED
    }

    /**
     * @param price цена в Coins (0 — не продаётся: заработанное, задание, событие)
     * @param coins баланс игрока (меньше 0 — неизвестен: core не ответил)
     */
    public static State state(boolean owned, boolean equipped, int price, long coins) {
        if (owned) return equipped ? State.EQUIPPED : State.OWNED;
        if (price <= 0) return State.LOCKED;
        return coins < 0 || coins >= price ? State.AFFORDABLE : State.EXPENSIVE;
    }

    /** Сколько Coins не хватает на покупку (0 — хватает или баланс неизвестен). */
    public static long need(int price, long coins) {
        if (price <= 0 || coins < 0) return 0;
        return Math.max(0, price - coins);
    }

    /** Доля пройденного по дорожке 0..1 ({@code n <= 0} — дорожки нет: 0). */
    public static double progress(long cur, long n) {
        if (n <= 0) return 0;
        return Math.max(0D, Math.min(1D, (double) Math.max(0, cur) / n));
    }

    /** Короткий процент для плитки («42%»): 99% не округляется до 100, пока не дошёл. */
    public static int percent(long cur, long n) {
        if (n <= 0) return 0;
        if (cur >= n) return 100;
        return (int) Math.min(99, Math.floor(progress(cur, n) * 100));
    }

    /**
     * Порядок витрины: надетое, своё, то, что можно купить сейчас, дорогое, закрытое (ближе к получению — раньше).
     * Внутри группы — порядок ответа сервера (сортировка стабильная).
     */
    public static <T> Comparator<T> order(Function<T, State> state, ToDoubleFunction<T> progress) {
        return Comparator.<T>comparingInt(t -> state.apply(t).ordinal())
                .thenComparingDouble(t -> state.apply(t) == State.LOCKED ? -progress.applyAsDouble(t) : 0D);
    }
}
