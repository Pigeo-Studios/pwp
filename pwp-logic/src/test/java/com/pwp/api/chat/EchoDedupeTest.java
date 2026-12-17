package com.pwp.api.chat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class EchoDedupeTest {
    @Test
    void ownFirstThenFeedShowsOnce() {
        EchoDedupe d = new EchoDedupe();
        assertTrue(d.claimOwn(7));
        assertFalse(d.claimFeed(7));
        assertEquals(0, d.size());
    }

    @Test
    void feedFirstThenLateOwnShowsOnce() {
        // гонка: лента принесла строку раньше ответа core на отправку
        EchoDedupe d = new EchoDedupe();
        assertTrue(d.claimFeed(7));
        assertFalse(d.claimOwn(7));
        assertEquals(0, d.size());
    }

    @Test
    void foreignFeedLinesAlwaysShown() {
        EchoDedupe d = new EchoDedupe();
        assertTrue(d.claimFeed(1));
        assertTrue(d.claimFeed(2));
        assertTrue(d.claimOwn(3));
        assertTrue(d.claimFeed(4));
    }

    @Test
    void memoryIsBounded() {
        EchoDedupe d = new EchoDedupe();
        for (long i = 0; i < 10_000; i++) {
            d.claimFeed(i);
            d.claimOwn(100_000 + i);
        }
        assertTrue(d.size() <= 2 * EchoDedupe.CAP);
        d.clear();
        assertEquals(0, d.size());
    }
}
