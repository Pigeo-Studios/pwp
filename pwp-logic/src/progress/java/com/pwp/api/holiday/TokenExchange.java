package com.pwp.api.holiday;

/**
 * Обмен остатка праздничной валюты на Coins, когда событие кончилось совсем ({@code docs/HOLIDAY_EVENTS_PLAN.md}
 * §4.2). Расчёт курса: 1 валюта «по времени» ≈ 7,5 Coins (≈ 20 валюты и ≈ 150 Coins за матч), «по вещи» ≈ 14 Coins
 * (отделка 140 ≈ редкая вещь за 2000); обмен — ≈ 20 % ценности по вещи, как распыление кейса, — 3 Coins. Чтобы
 * событие не стало «×2 Coins» для копящих, курс ступенчатый: первые {@code firstAmount} — по {@code firstRate}, всё
 * сверх — по {@code restRate}. Ничего не сгорает.
 */
public final class TokenExchange {
    public static final int FIRST_AMOUNT = 300;
    public static final int FIRST_RATE = 3;
    public static final int REST_RATE = 1;

    private TokenExchange() {}

    /** Coins за остаток по умолчанию. */
    public static long coins(long leftover) {
        return coins(leftover, FIRST_AMOUNT, FIRST_RATE, REST_RATE);
    }

    /** Coins за остаток {@code leftover}; отрицательные параметры — 0. */
    public static long coins(long leftover, int firstAmount, int firstRate, int restRate) {
        long left = Math.max(0, leftover);
        long first = Math.min(left, Math.max(0, firstAmount));
        return first * Math.max(0, firstRate) + (left - first) * Math.max(0, restRate);
    }
}
