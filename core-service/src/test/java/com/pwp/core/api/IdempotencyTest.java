package com.pwp.core.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pwp.core.model.ApiResponse;
import io.javalin.Javalin;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class IdempotencyTest {

    @Test
    void onlyRewardPathsWithValidKey() {
        assertEquals("/api/v1/xp/add|m-1:u-2:xp", Idempotency.scopedKey("POST", "/api/v1/xp/add", "m-1:u-2:xp"));
        assertEquals("/api/v1/xp/add|m-1:u-2:xp", Idempotency.scopedKey("post", "/api/v1/xp/add/", "m-1:u-2:xp"));
        assertNull(Idempotency.scopedKey("GET", "/api/v1/xp/add", "m-1:u-2:xp"));
        assertNull(Idempotency.scopedKey("POST", "/api/v1/shop/buy", "m-1:u-2:xp"));
        assertNull(Idempotency.scopedKey("POST", "/api/v1/xp/add", null));
        assertNull(Idempotency.scopedKey("POST", "/api/v1/xp/add", "short"));
        assertNull(Idempotency.scopedKey("POST", "/api/v1/xp/add", "bad key with spaces"));
    }

    @Test
    void storesOnlySuccess() {
        assertTrue(Idempotency.storable(200, "{\"success\":true,\"data\":1}"));
        assertFalse(Idempotency.storable(200, "{\"success\":false,\"error\":\"internal error\"}"));
        assertFalse(Idempotency.storable(500, "{\"success\":true}"));
        assertFalse(Idempotency.storable(200, null));
    }

    @Test
    void retryReturnsSavedAnswerWithoutSecondCredit() throws Exception {
        Map<String, Idempotency.Saved> db = new ConcurrentHashMap<>();
        Idempotency.Store store = new Idempotency.Store() {
            @Override
            public Idempotency.Saved find(String key) {
                return db.get(key);
            }

            @Override
            public void save(String key, int status, String body, long now) {
                db.putIfAbsent(key, new Idempotency.Saved(status, body));
            }
        };
        AtomicInteger credited = new AtomicInteger();
        Javalin app = Javalin.create(cfg -> {
            cfg.showJavalinBanner = false;
            GsonMapper.apply(cfg);
        });
        Idempotency.install(app, store);
        app.post("/api/v1/xp/add", ctx -> ctx.json(ApiResponse.ok(Map.of("total", credited.addAndGet(100)))));
        app.start(0);
        try {
            HttpClient http = HttpClient.newHttpClient();
            String base = "http://127.0.0.1:" + app.port() + "/api/v1/xp/add";
            String first = post(http, base, "match-7:player-1:xp");
            String retry = post(http, base, "match-7:player-1:xp");
            assertEquals(first, retry, "повтор — тот же ответ");
            assertEquals(100, credited.get(), "начислено один раз");
            post(http, base, "match-7:player-2:xp");
            post(http, base, null);
            assertEquals(300, credited.get(), "другой ключ и запрос без ключа — выполняются");
        } finally {
            app.stop();
        }
    }

    private static String post(HttpClient http, String url, String key) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(url)).POST(HttpRequest.BodyPublishers.ofString("{}"));
        if (key != null) b.header(Idempotency.HEADER, key);
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString()).body();
    }
}
