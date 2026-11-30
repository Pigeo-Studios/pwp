package com.pigeostudios.pwp.warfare.bots;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

class BotHandoffTest {
    @Test
    void survivesRoundTrip() {
        BotHandoff h = new BotHandoff(
                12, "capture", "stay", true, false, true, true, true, "air", true, "C:\\lobby\\pwp_bots_back.json");
        assertEquals(h, BotHandoff.parse(h.toJson()));
        assertEquals(3, h.withCount(3).count());
    }

    @Test
    void rejectsBrokenOrEmpty() {
        assertNull(BotHandoff.parse("{"));
        assertNull(BotHandoff.parse(""));
        assertNull(BotHandoff.parse("{\"count\":0,\"blue\":\"stay\",\"red\":\"stay\"}"));
        assertNull(BotHandoff.parse("{\"count\":5,\"blue\":\"fly\",\"red\":\"stay\"}"));
        assertNull(BotHandoff.parse("{\"count\":5}"));
    }
}
