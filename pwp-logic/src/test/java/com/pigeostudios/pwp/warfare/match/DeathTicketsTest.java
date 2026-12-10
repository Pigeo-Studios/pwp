package com.pigeostudios.pwp.warfare.match;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class DeathTicketsTest {
    @Test
    void commanderCostsDouble() {
        assertEquals(2, DeathTickets.cost(2, false));
        assertEquals(4, DeathTickets.cost(2, true));
        assertEquals(1, DeathTickets.cost(1, false));
        assertEquals(2, DeathTickets.cost(1, true));
    }

    @Test
    void neverNegative() {
        assertEquals(0, DeathTickets.cost(-3, true));
        assertEquals(0, DeathTickets.cost(0, false));
    }
}
