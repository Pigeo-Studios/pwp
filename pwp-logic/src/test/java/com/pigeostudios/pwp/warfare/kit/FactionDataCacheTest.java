package com.pigeostudios.pwp.warfare.kit;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.pigeostudios.pwp.warfare.kit.FactionDataCache.Entry;
import com.pigeostudios.pwp.warfare.kit.FactionDataCache.Source;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class FactionDataCacheTest {

    private static JsonObject response(int n) {
        JsonObject o = new JsonObject();
        JsonArray a = new JsonArray();
        for (int i = 0; i < n; i++) {
            JsonObject kit = new JsonObject();
            kit.addProperty("kitName", "kit" + i);
            a.add(kit);
        }
        o.add("data", a);
        return o;
    }

    @Test
    void freshAnswerWinsAndCacheIsNotRead() {
        AtomicInteger reads = new AtomicInteger();
        var c = FactionDataCache.choose(response(2), false, () -> {
            reads.incrementAndGet();
            return new Entry(response(1), 1L);
        });
        assertEquals(Source.FRESH, c.source());
        assertNull(c.entry());
        assertEquals(0, reads.get());
        // свежий ответ заменяет уже применённый запас
        assertEquals(
                Source.FRESH, FactionDataCache.choose(response(0), true, null).source());
    }

    @Test
    void failureUsesCacheOnceThenKeepsIt() {
        Entry saved = new Entry(response(3), 123L);
        var first = FactionDataCache.choose(null, false, () -> saved);
        assertEquals(Source.CACHE, first.source());
        assertSame(saved, first.entry());
        // запас уже применён — файл заново не читаем, ждём core
        AtomicInteger reads = new AtomicInteger();
        var again = FactionDataCache.choose(new JsonObject(), true, () -> {
            reads.incrementAndGet();
            return saved;
        });
        assertEquals(Source.KEEP, again.source());
        assertEquals(0, reads.get());
    }

    @Test
    void failureWithoutCacheWaits() {
        assertEquals(
                Source.NONE, FactionDataCache.choose(null, false, () -> null).source());
        assertEquals(Source.NONE, FactionDataCache.choose(null, false, null).source());
        // ответ без массива data — не годен
        JsonObject bad = new JsonObject();
        bad.addProperty("data", "oops");
        assertEquals(
                Source.NONE, FactionDataCache.choose(bad, false, () -> null).source());
    }

    @Test
    void roundTrip() {
        String text = FactionDataCache.write("rf", "kits", response(2), 1_700_000_000_000L);
        Entry e = FactionDataCache.read(text, "rf", "kits");
        assertEquals(1_700_000_000_000L, e.savedAt());
        assertEquals(2, e.response().getAsJsonArray("data").size());
    }

    @Test
    void corruptOrForeignFileIsRejected() {
        String good = FactionDataCache.write("rf", "kits", response(1), 5L);
        assertThrows(IllegalArgumentException.class, () -> FactionDataCache.read("{\"version\":1,", "rf", "kits"));
        assertThrows(IllegalArgumentException.class, () -> FactionDataCache.read("", "rf", "kits"));
        assertThrows(IllegalArgumentException.class, () -> FactionDataCache.read("[1,2]", "rf", "kits"));
        assertThrows(IllegalArgumentException.class, () -> FactionDataCache.read(good, "usa", "kits"));
        assertThrows(IllegalArgumentException.class, () -> FactionDataCache.read(good, "rf", "vehicles"));
        assertThrows(
                IllegalArgumentException.class,
                () -> FactionDataCache.read(good.replace("\"version\":1", "\"version\":9"), "rf", "kits"));
        assertThrows(
                IllegalArgumentException.class,
                () -> FactionDataCache.read(
                        "{\"version\":1,\"faction\":\"rf\",\"kind\":\"kits\",\"response\":{\"data\":5}}",
                        "rf",
                        "kits"));
        assertThrows(
                IllegalArgumentException.class,
                () -> FactionDataCache.read("{\"version\":\"x\",\"faction\":\"rf\"}", "rf", "kits"));
    }

    @Test
    void fileNameIsSafe() {
        assertEquals("kits-rf.json", FactionDataCache.fileName("rf", "kits"));
        assertEquals("vehicles-____etc.json", FactionDataCache.fileName("../\\Etc", "VEHICLES"));
        assertEquals("kits-_.json", FactionDataCache.fileName(null, "kits"));
    }

    @Test
    void dateText() {
        assertEquals("2023-11-14 22:13", FactionDataCache.dateText(1_700_000_000_000L, ZoneOffset.UTC));
        assertEquals("?", FactionDataCache.dateText(0L, ZoneOffset.UTC));
    }
}
