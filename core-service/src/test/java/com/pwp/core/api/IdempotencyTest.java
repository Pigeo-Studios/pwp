package com.pwp.core.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pwp.core.model.ApiResponse;
import io.javalin.Javalin;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class IdempotencyTest {

    /** Хранилище в памяти с той же атомарностью, что PRIMARY KEY в базе. */
    static final class MemStore implements Idempotency.Store {
        final Map<String, Idempotency.Saved> db = new ConcurrentHashMap<>();
        final Map<String, Long> created = new ConcurrentHashMap<>();

        @Override
        public Idempotency.Saved find(String key) {
            return db.get(key);
        }

        @Override
        public synchronized boolean reserve(String key, long now) {
            if (db.containsKey(key)) return false;
            db.put(key, new Idempotency.Saved(Idempotency.PENDING, ""));
            created.put(key, now);
            return true;
        }

        @Override
        public synchronized boolean takeOver(String key, long now, long staleBefore) {
            Idempotency.Saved s = db.get(key);
            if (s == null || s.status() != Idempotency.PENDING || created.get(key) >= staleBefore) return false;
            created.put(key, now);
            return true;
        }

        @Override
        public synchronized void save(String key, int status, String body, long now) {
            db.put(key, new Idempotency.Saved(status, body));
            created.put(key, now);
        }

        @Override
        public synchronized void release(String key) {
            Idempotency.Saved s = db.get(key);
            if (s != null && s.status() == Idempotency.PENDING) db.remove(key);
        }
    }

    Javalin app;
    String base;
    final HttpClient http = HttpClient.newHttpClient();
    final MemStore store = new MemStore();
    final AtomicInteger credited = new AtomicInteger();
    volatile CountDownLatch gate = new CountDownLatch(0);
    volatile boolean fail;
    volatile boolean boom;
    long oldWait;

    @BeforeEach
    void start() {
        oldWait = Idempotency.WAIT_MS;
        app = Javalin.create(cfg -> {
            cfg.showJavalinBanner = false;
            GsonMapper.apply(cfg);
        });
        Idempotency.install(app, store);
        app.post("/api/v1/xp/add", ctx -> {
            gate.await(10, TimeUnit.SECONDS);
            if (boom) throw new IllegalStateException("сбой хэндлера");
            if (fail) {
                ctx.json(ApiResponse.error("internal error"));
                return;
            }
            ctx.json(ApiResponse.ok(Map.of("total", credited.addAndGet(100))));
        });
        app.start(0);
        base = "http://127.0.0.1:" + app.port() + "/api/v1/xp/add";
    }

    @AfterEach
    void stop() {
        app.stop();
        Idempotency.WAIT_MS = oldWait;
    }

    @Test
    void onlyRewardPathsWithValidKey() {
        assertEquals("/api/v1/xp/add|k:1:u|m-1:u-2:xp", Idempotency.scopedKey("POST", "/api/v1/xp/add", "m-1:u-2:xp", "k:1:u"));
        assertEquals("/api/v1/xp/add|-|m-1:u-2:xp", Idempotency.scopedKey("post", "/api/v1/xp/add/", "m-1:u-2:xp", null));
        assertNull(Idempotency.scopedKey("GET", "/api/v1/xp/add", "m-1:u-2:xp", "s"));
        assertNull(Idempotency.scopedKey("POST", "/api/v1/shop/buy", "m-1:u-2:xp", "s"));
        assertNull(Idempotency.scopedKey("POST", "/api/v1/xp/add", null, "s"));
        assertNull(Idempotency.scopedKey("POST", "/api/v1/xp/add", "short", "s"));
        assertNull(Idempotency.scopedKey("POST", "/api/v1/xp/add", "bad key with spaces", "s"));
        // участие решается без тела: чужой путь (кадр античита) тело не разбирает
        assertTrue(Idempotency.participates("POST", "/api/v1/xp/add/", "m-1:u-2:xp"));
        assertFalse(Idempotency.participates("POST", "/api/v1/anticheat/frame", "m-1:u-2:xp"));
        assertFalse(Idempotency.participates("GET", "/api/v1/xp/add", "m-1:u-2:xp"));
        // в базе — хэш области: 64 символа при любой длине ключа
        String longScope = Idempotency.scopedKey("POST", "/api/v1/admin/grant", "x".repeat(120), "a:" + "f".repeat(36) + ":nick");
        assertEquals(64, Idempotency.storageKey(longScope).length());
        assertEquals("abc", Idempotency.target("{\"uuid\":\"ABC\",\"amount\":5}"));
        assertEquals("", Idempotency.target("not json"));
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
        String first = post("match-7:player-1:xp", "{}", null).body();
        String retry = post("match-7:player-1:xp", "{}", null).body();
        assertEquals(first, retry, "повтор — тот же ответ");
        assertEquals(100, credited.get(), "начислено один раз");
        post("match-7:player-2:xp", "{}", null);
        post(null, "{}", null);
        assertEquals(300, credited.get(), "другой ключ и запрос без ключа — выполняются");
    }

    @Test
    void parallelRequestsWithOneKeyCreditOnce() throws Exception {
        gate = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(6);
        try {
            List<Future<HttpResponse<String>>> all = new java.util.ArrayList<>();
            for (int i = 0; i < 6; i++) all.add(pool.submit(() -> post("match-9:player-1:xp", "{}", null)));
            awaitPending();
            Thread.sleep(300); // остальные пять — в core и ждут первый
            gate.countDown();
            String body = null;
            for (Future<HttpResponse<String>> f : all) {
                HttpResponse<String> r = f.get(10, TimeUnit.SECONDS);
                assertEquals(200, r.statusCode());
                if (body == null) body = r.body();
                assertEquals(body, r.body(), "все получили один ответ");
            }
            assertEquals(100, credited.get(), "начислено один раз");
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void stillRunningAfterWaitIs503WithRetryAfter() throws Exception {
        Idempotency.WAIT_MS = 200;
        gate = new CountDownLatch(1);
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            Future<HttpResponse<String>> first = pool.submit(() -> post("match-10:player-1:xp", "{}", null));
            awaitPending();
            HttpResponse<String> second = post("match-10:player-1:xp", "{}", null);
            // «в работе» — 503 + Retry-After: мод повторяет, а не бросает запись (409 счёл бы отказом)
            assertEquals(503, second.statusCode(), second.body());
            assertEquals(String.valueOf(Idempotency.RETRY_AFTER_S), second.headers().firstValue("Retry-After").orElse(""));
            gate.countDown();
            assertEquals(200, first.get(10, TimeUnit.SECONDS).statusCode());
            assertEquals(100, credited.get());
            // готов — повтор получает сохранённый ответ
            assertEquals(200, post("match-10:player-1:xp", "{}", null).statusCode());
            assertEquals(100, credited.get());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void failureReleasesKeyAndRetryRuns() throws Exception {
        fail = true;
        post("match-11:player-1:xp", "{}", null);
        assertTrue(store.db.isEmpty(), "ошибка не оставляет резерв");
        fail = false;
        post("match-11:player-1:xp", "{}", null);
        assertEquals(100, credited.get(), "повтор после ошибки выполнился");

        // исключение в хэндлере (500) тоже снимает резерв: повтор не ждёт и не получает 409
        boom = true;
        assertEquals(500, post("match-11:player-2:xp", "{}", null).statusCode());
        boom = false;
        assertTrue(store.db.values().stream().noneMatch(v -> v.status() == Idempotency.PENDING), "резерв снят");
        assertEquals(200, post("match-11:player-2:xp", "{}", null).statusCode());
        assertEquals(200, credited.get());
    }

    @Test
    void keyIsScopedByCallerAndPlayer() throws Exception {
        post("match-12:xp", "{\"uuid\":\"u-1\"}", "Bearer server-a");
        post("match-12:xp", "{\"uuid\":\"u-2\"}", "Bearer server-a");
        post("match-12:xp", "{\"uuid\":\"u-1\"}", "Bearer server-b");
        assertEquals(300, credited.get(), "тот же ключ для другого игрока или другого вызывающего — свой");
        post("match-12:xp", "{\"uuid\":\"U-1\"}", "Bearer server-a");
        assertEquals(300, credited.get(), "повтор того же — не начисляет");
        assertNotEquals(0, store.db.size());
        for (String k : store.db.keySet()) assertFalse(k.contains("server-a"), "ключ API в базу не попадает");
    }

    /** Ждёт, пока первый запрос займёт ключ (без этого второй мог прийти раньше первого). */
    private void awaitPending() throws InterruptedException {
        long until = System.currentTimeMillis() + 5_000;
        while (store.db.values().stream().noneMatch(v -> v.status() == Idempotency.PENDING)) {
            if (System.currentTimeMillis() > until) throw new AssertionError("первый запрос не дошёл до core");
            Thread.sleep(10);
        }
    }

    private HttpResponse<String> post(String key, String body, String auth) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base)).POST(HttpRequest.BodyPublishers.ofString(body));
        if (key != null) b.header(Idempotency.HEADER, key);
        if (auth != null) b.header("Authorization", auth);
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }
}
