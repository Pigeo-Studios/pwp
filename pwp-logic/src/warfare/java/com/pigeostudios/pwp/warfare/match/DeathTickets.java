package com.pigeostudios.pwp.warfare.match;

/**
 * Цена смерти бойца в тикетах. Как в Squad: командир стоит вдвое дороже рядового (там 2 против 1); база —
 * настройка матча {@code deathTicketCost} (у PWP пулы тикетов крупнее, поэтому и база своя). Режимы без тикетов
 * обнуляет {@code MatchState.ticketCost} поверх этого числа.
 */
public final class DeathTickets {
    private DeathTickets() {}

    public static final int COMMANDER_FACTOR = 2;

    public static int cost(int base, boolean commander) {
        int b = Math.max(0, base);
        return commander ? b * COMMANDER_FACTOR : b;
    }
}
