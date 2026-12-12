package com.pwp.api.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

class CoreApiDataTest {
    @Test
    void refusalKeepsCoreErrorAndStatus() {
        // 403/429 — деловой отказ, не «core недоступен»: текст core и код доходят до вызывающего
        JsonObject r = CoreApi.refusal(403, "{\"success\":false,\"error\":\"forbidden\"}");
        assertFalse(r.get("success").getAsBoolean());
        assertEquals("forbidden", r.get("error").getAsString());
        assertEquals(403, CoreApi.httpStatus(r));

        JsonObject html = CoreApi.refusal(429, "<html>Too Many</html>");
        assertEquals(429, CoreApi.httpStatus(html));
        assertEquals("http 429", html.get("error").getAsString());
        assertEquals(0, CoreApi.httpStatus(null));
        assertEquals(
                0,
                CoreApi.httpStatus(JsonParser.parseString("{\"success\":true}").getAsJsonObject()));
    }

    @Test
    void heartbeatWithoutMatchIsMinimal() {
        JsonObject body = new Heartbeat("lobby", 12).toJson();
        assertEquals("lobby", body.get("server").getAsString());
        assertEquals(12, body.get("online").getAsInt());
        assertFalse(body.has("port"));
        assertFalse(body.has("mapName"));
    }

    @Test
    void heartbeatSeedingFieldsAreFlat() {
        // этап 9: пороги лобби для GET /api/v1/public/seeding core — плоско, как остальные поля
        JsonObject body = new Heartbeat("lobby", 3).seeding(2, 20, 6).toJson();
        assertEquals(2, body.get("minPlayers").getAsInt());
        assertEquals(20, body.get("seedingBelow").getAsInt());
        assertEquals(6, body.get("warmupBelow").getAsInt());
        assertFalse(new Heartbeat("lobby", 3).toJson().has("seedingBelow"));
    }

    @Test
    void heartbeatMatchFieldsAreFlat() {
        // Формат core-service: поля матча на верхнем уровне тела (как в прежнем CoreServerApi)
        JsonObject body = new Heartbeat("match_1", 30)
                .port(25601)
                .match("takmachka", "aas", "usa", null, 200, 150, "PLAYING", 80, 1000L, 30)
                .toJson();
        assertEquals(25601, body.get("port").getAsInt());
        assertEquals("takmachka", body.get("mapName").getAsString());
        assertEquals("", body.get("redFaction").getAsString());
        assertEquals(150, body.get("redScore").getAsInt());
        assertEquals("PLAYING", body.get("phase").getAsString());
    }

    @Test
    void heartbeatLayerOnlyWithMatch() {
        // слой — плоские поля рядом с матчем; без матча и с пустым id не шлётся
        JsonObject body = new Heartbeat("match_1", 30)
                .match("takmachka", "aas", "usa", "rus", 200, 150, "PLAYING", 80, 1000L, 30)
                .layer("takmachka_aas_night", "night", "fog")
                .toJson();
        assertEquals("takmachka_aas_night", body.get("layer").getAsString());
        assertEquals("night", body.get("layerTime").getAsString());
        assertEquals("fog", body.get("layerWeather").getAsString());
        assertFalse(
                new Heartbeat("lobby", 1).layer("x", "night", "fog").toJson().has("layer"));
        assertFalse(new Heartbeat("m", 1)
                .match("m", "aas", null, null, 0, 0, "", 0, 0L, 0)
                .layer("", "night", "fog")
                .toJson()
                .has("layer"));
    }

    @Test
    void heartbeatPerfFields() {
        // 25 мс на тик — 20 TPS (потолок), 100 мс — 10 TPS; аптайм и heap есть всегда, CPU — если JVM отдаёт
        JsonObject ok = new Heartbeat("lobby", 1).perf(25).toJson();
        assertEquals(20.0, ok.get("tps").getAsDouble());
        assertEquals(25.0, ok.get("mspt").getAsDouble());
        assertTrue(ok.has("uptimeSec"));
        assertTrue(ok.get("heapMaxMb").getAsLong() > 0);
        assertEquals(
                10.0, new Heartbeat("lobby", 1).perf(100).toJson().get("tps").getAsDouble());
        assertEquals(
                0.0,
                new Heartbeat("lobby", 1).perf(Double.NaN).toJson().get("tps").getAsDouble());
    }

    @Test
    void responseHelpers() {
        JsonObject ok =
                JsonParser.parseString("{\"success\":true,\"data\":{\"a\":1}}").getAsJsonObject();
        JsonObject arr =
                JsonParser.parseString("{\"success\":true,\"data\":[1,2]}").getAsJsonObject();
        assertTrue(CoreApi.isSuccess(ok));
        assertFalse(CoreApi.isSuccess(null));
        assertEquals(1, CoreApi.dataObject(ok).get("a").getAsInt());
        assertNull(CoreApi.dataObject(arr));
        assertEquals(2, CoreApi.dataArray(arr).size());
        assertNull(CoreApi.dataArray(null));
    }

    @Test
    void matchPolicyKeepsLastKnownValueWhenServiceDown() {
        MatchPolicy.apply(JsonParser.parseString("{\"canStartNewMatch\":false,\"reason\":\"тех. работы\"}")
                .getAsJsonObject());
        assertFalse(MatchPolicy.cachedCanStart());
        assertEquals("тех. работы", MatchPolicy.cachedReason());

        MatchPolicy.apply(null); // core-service недоступен — значение не сбрасывается
        assertFalse(MatchPolicy.cachedCanStart());

        MatchPolicy.apply(JsonParser.parseString("{\"canStartNewMatch\":true,\"reason\":null}")
                .getAsJsonObject());
        assertTrue(MatchPolicy.cachedCanStart());
        assertNull(MatchPolicy.cachedReason());
    }
}
