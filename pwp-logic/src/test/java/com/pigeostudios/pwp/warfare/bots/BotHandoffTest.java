package com.pigeostudios.pwp.warfare.bots;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;
import org.junit.jupiter.api.Test;

class BotHandoffTest {
    @Test
    void survivesRoundTrip() {
        BotHandoff h = new BotHandoff(
                12,
                "capture",
                "stay",
                true,
                false,
                true,
                true,
                true,
                "air",
                true,
                "C:\\lobby\\pwp_bots_back.json",
                true,
                List.of("BOT_01", "BOT_07"));
        assertEquals(h, BotHandoff.parse(h.toJson()));
        assertEquals(3, h.withCount(3).count());
        assertEquals(List.of("BOT_01", "BOT_07"), h.withCount(3).names());
    }

    @Test
    void oldFileWithoutNamesAndForeignNamesDropped() {
        BotHandoff old = BotHandoff.parse("{\"count\":2,\"blue\":\"stay\",\"red\":\"stay\",\"fire\":\"off\"}");
        assertEquals(List.of(), old.namesOrEmpty());
        assertFalse(old.partyBots());
        BotHandoff odd = BotHandoff.parse(
                "{\"count\":2,\"blue\":\"stay\",\"red\":\"stay\",\"fire\":\"off\",\"names\":[\"Notch\",\"BOT_03\"]}");
        assertEquals(List.of("BOT_03"), odd.names());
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
