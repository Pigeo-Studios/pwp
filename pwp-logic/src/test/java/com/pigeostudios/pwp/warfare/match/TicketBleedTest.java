package com.pigeostudios.pwp.warfare.match;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.pigeostudios.pwp.warfare.match.TicketBleed.Side;
import org.junit.jupiter.api.Test;

class TicketBleedTest {
    @Test
    void majorityBleedsInFreeModes() {
        assertEquals(Side.RED, TicketBleed.bleeding("micro", 2, 1, 4));
        assertEquals(Side.BLUE, TicketBleed.bleeding("micro", 1, 3, 4));
        assertEquals(Side.NONE, TicketBleed.bleeding("micro", 2, 2, 4));
        assertEquals(Side.NONE, TicketBleed.bleeding("micro", 0, 0, 4));
        assertEquals(Side.RED, TicketBleed.bleeding("skirmish", 1, 0, 3));
    }

    @Test
    void aasRuleUnchanged() {
        // AAS: теряет команда без точек, если у врага все, кроме одной
        assertEquals(Side.BLUE, TicketBleed.bleeding("aas", 0, 4, 5));
        assertEquals(Side.NONE, TicketBleed.bleeding("aas", 0, 3, 5));
        assertEquals(Side.NONE, TicketBleed.bleeding("aas", 1, 4, 5));
        assertEquals(Side.RED, TicketBleed.bleeding("raas", 5, 0, 5));
        assertEquals(Side.BLUE, TicketBleed.bleeding(null, 0, 2, 3), "неизвестный режим — AAS");
    }

    @Test
    void noBleed() {
        assertEquals(Side.NONE, TicketBleed.bleeding("invasion", 0, 5, 5));
        assertEquals(Side.NONE, TicketBleed.bleeding("warmup", 0, 1, 1));
        assertEquals(Side.NONE, TicketBleed.bleeding("training", 0, 3, 3));
        assertEquals(Side.NONE, TicketBleed.bleeding("micro", 0, 0, 0));
    }
}
