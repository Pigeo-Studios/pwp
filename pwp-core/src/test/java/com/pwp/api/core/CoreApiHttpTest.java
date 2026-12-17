package com.pwp.api.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

/** Отказ core 4xx — деловой ответ с кодом и текстом; 5xx, 408, 429 и не-JSON — «core недоступен» (null, повтор). */
class CoreApiHttpTest {
    @Test
    void okBodyParsed() {
        JsonObject r = CoreApi.fromHttp(200, "{\"success\":true,\"data\":1}");
        assertEquals(1, r.get("data").getAsInt());
        assertEquals(0, CoreApi.httpStatus(r));
    }

    @Test
    void clientErrorsAreRejectionsWithText() {
        JsonObject r = CoreApi.fromHttp(403, "{\"title\":\"Forbidden\"}");
        assertFalse(CoreApi.isSuccess(r));
        assertEquals(403, CoreApi.httpStatus(r));
        assertEquals("Forbidden", r.get("error").getAsString());
        assertEquals("http 404", CoreApi.fromHttp(404, "not json").get("error").getAsString());
    }

    @Test
    void outagesAreNull() {
        assertNull(CoreApi.fromHttp(500, "{}"));
        assertNull(CoreApi.fromHttp(503, ""));
        assertNull(CoreApi.fromHttp(429, "{\"error\":\"rate\"}"));
        assertNull(CoreApi.fromHttp(408, ""));
        assertNull(CoreApi.fromHttp(200, "<html>"));
    }

    @Test
    void inProgressIsRetried() {
        // 503 «тот же Idempotency-Key ещё в работе» — null, повтор; 409 того же смысла от старого core — тоже повтор
        assertTrue(CoreApi.retryable(CoreApi.fromHttp(503, "{\"success\":false,\"error\":\"in progress\"}")));
        assertTrue(CoreApi.retryable(CoreApi.refusal(
                409, "{\"success\":false,\"error\":\"request with this Idempotency-Key in progress\"}")));
        // прочие отказы и успех — не повторяются
        assertFalse(CoreApi.retryable(CoreApi.refusal(409, "{\"error\":\"duplicate\"}")));
        assertFalse(CoreApi.retryable(CoreApi.refusal(403, "{\"error\":\"in progress\"}")));
        assertFalse(CoreApi.retryable(CoreApi.fromHttp(200, "{\"success\":true}")));
    }
}
