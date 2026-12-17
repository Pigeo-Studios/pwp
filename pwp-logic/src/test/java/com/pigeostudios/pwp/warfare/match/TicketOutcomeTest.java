package com.pigeostudios.pwp.warfare.match;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.pigeostudios.pwp.warfare.match.TicketBleed.Side;
import org.junit.jupiter.api.Test;

class TicketOutcomeTest {
    @Test
    void bothHaveTicketsNoWinner() {
        assertEquals(Side.NONE, TicketOutcome.decide(1, 5, 0, 0, true));
    }

    @Test
    void oneOutOtherWins() {
        assertEquals(Side.RED, TicketOutcome.decide(0, 5, 3, 0, true));
        assertEquals(Side.BLUE, TicketOutcome.decide(7, -2, 0, 3, false));
    }

    @Test
    void bothOutLessOvershootWins() {
        // синие не проигрывают «по старшинству»: у красных минус больше — победа синих
        assertEquals(Side.BLUE, TicketOutcome.decide(0, -3, 0, 5, false));
        assertEquals(Side.RED, TicketOutcome.decide(-4, -1, 5, 0, true));
    }

    @Test
    void equalTicketsThenPointsThenCoin() {
        assertEquals(Side.BLUE, TicketOutcome.decide(0, 0, 3, 2, false));
        assertEquals(Side.RED, TicketOutcome.decide(-1, -1, 1, 4, true));
        assertEquals(Side.BLUE, TicketOutcome.decide(0, 0, 2, 2, true));
        assertEquals(Side.RED, TicketOutcome.decide(0, 0, 2, 2, false));
    }
}
