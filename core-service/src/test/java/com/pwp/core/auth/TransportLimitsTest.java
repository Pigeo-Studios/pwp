package com.pwp.core.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pwp.core.CoreApplication;
import com.pwp.core.api.ApiErrors;
import com.pwp.core.api.GsonMapper;
import io.javalin.Javalin;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Проверка безопасности 13.12 (docs/SECURITY_REVIEW.md): аноним не заставляет core читать большое тело до проверки
 * подписи; authlib ограничен по адресу, кроме игровых серверов с этой машины; агент античита — лимит до БД.
 */
class TransportLimitsTest {
    Javalin app;
    HttpClient http;
    String base;
    final List<String> lookups = new ArrayList<>();
    AuthMiddleware.SecretLookup old;

    @BeforeEach
    void start() {
        old = AuthMiddleware.secretByAccess;
        AuthMiddleware.secretByAccess = token -> {
            lookups.add(token);
            return null;
        };
        CoreApplication.Config cfg = new CoreApplication.Config();
        app = Javalin.create(c -> {
            c.showJavalinBanner = false;
            GsonMapper.apply(c);
        });
        ApiErrors.install(app);
        app.before("/api/*", ctx -> AuthMiddleware.handle(ctx, cfg.api));
        app.before("/authlib/*", AuthMiddleware::authlib);
        app.post("/api/v1/players/x", ctx -> ctx.result("ok"));
        app.post("/api/v1/launcher/anticheat/detect", ctx -> ctx.result("ok"));
        app.post("/api/v1/launcher/anticheat/screenshot", ctx -> ctx.result("ok"));
        app.post("/api/v1/match/save", ctx -> ctx.result("ok"));
        app.get("/authlib/session/minecraft/hasJoined", ctx -> ctx.status(204));
        app.start(0);
        http = HttpClient.newHttpClient();
        base = "http://127.0.0.1:" + app.port();
    }

    @AfterEach
    void stop() {
        app.stop();
        AuthMiddleware.secretByAccess = old;
    }

    private HttpResponse<String> send(HttpRequest.Builder b) throws Exception {
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpRequest.Builder post(String path, String body, String ip) {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + path))
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .header("Content-Type", "application/json");
        if (ip != null) b.header("X-Forwarded-For", ip);
        return b;
    }

    @Test
    void bigAnonymousBodyIsNotReadForTheToken() throws Exception {
        String big = "{\"accessToken\":\"big-token\",\"pad\":\"" + "x".repeat(200_000) + "\"}";
        var r = send(post("/api/v1/players/x", big, "10.40.0.1")
                .header("X-PWP-Sign", System.currentTimeMillis() + ":abc"));
        assertEquals(401, r.statusCode());
        assertTrue(lookups.isEmpty(), "токен из большого тела не ищется: " + lookups);

        // маленькое тело — как раньше: токен ищется (и не находится)
        var small = send(post("/api/v1/players/x", "{\"accessToken\":\"small-token\"}", "10.40.0.2")
                .header("X-PWP-Sign", System.currentTimeMillis() + ":abc"));
        assertEquals(401, small.statusCode());
        assertEquals(List.of("small-token"), lookups);
    }

    @Test
    void bodyOverGeneralLimitIsRejectedExceptAnticheatShot() throws Exception {
        String big = "{\"pad\":\"" + "x".repeat((int) AuthMiddleware.BODY_BYTES) + "\"}";
        // общий потолок — 413 до подписи и до чтения тела
        assertEquals(413, send(post("/api/v1/players/x", big, "10.43.0.1")).statusCode());
        // запись матча — свой потолок побольше: дошла до проверки подписи (401), а не 413
        assertEquals(401, send(post("/api/v1/match/save", big, "10.43.0.2")).statusCode());
        String huge = "{\"pad\":\"" + "x".repeat((int) AuthMiddleware.MATCH_BODY_BYTES) + "\"}";
        assertEquals(413, send(post("/api/v1/match/save", huge, "10.43.0.3")).statusCode());
        // кадр античита — единственный большой путь (дальше — проверка launch-токена)
        assertEquals(401, send(post("/api/v1/launcher/anticheat/screenshot", huge, "10.43.0.4")).statusCode());
    }

    @Test
    void authlibIsLimitedPerAddressButNotForLocalServers() throws Exception {
        String path = "/authlib/session/minecraft/hasJoined?username=a&serverId=b";
        int limited = 0;
        for (int i = 0; i < AuthMiddleware.AUTHLIB_PER_MINUTE + 5; i++) {
            var r = send(HttpRequest.newBuilder(URI.create(base + path)).header("X-Forwarded-For", "10.41.0.1"));
            if (r.statusCode() == 429) limited++;
        }
        assertEquals(5, limited);
        // игровой сервер на этой же машине (без прокси) — без лимита
        for (int i = 0; i < AuthMiddleware.AUTHLIB_PER_MINUTE + 5; i++) {
            assertEquals(204, send(HttpRequest.newBuilder(URI.create(base + path))).statusCode());
        }
        // тело authlib — килобайты
        var big = send(post("/authlib/session/minecraft/join", "x".repeat(40_000), "10.41.0.2"));
        assertEquals(413, big.statusCode());
    }

    @Test
    void ipv6NeighboursShareOneLimit() throws Exception {
        int limited = 0;
        for (int i = 0; i < AuthMiddleware.AUTHLIB_PER_MINUTE + 3; i++) {
            // разные адреса одной сети /64 — один счёт
            String ip = "2001:db8:1:2::" + Integer.toHexString(i + 1);
            var r = send(HttpRequest.newBuilder(URI.create(base + "/authlib/session/minecraft/hasJoined?username=a&serverId=b"))
                    .header("X-Forwarded-For", ip));
            if (r.statusCode() == 429) limited++;
        }
        assertEquals(3, limited);
    }

    @Test
    void anticheatAgentIsLimitedBeforeTheDatabase() throws Exception {
        int limited = 0;
        for (int i = 0; i < AuthMiddleware.LAUNCH_TOKEN_PER_MINUTE + 4; i++) {
            var r = send(post("/api/v1/launcher/anticheat/detect", "{}", "10.42.0.1")
                    .header("X-Launch-Token", "t" + i));
            if (r.statusCode() == 429) limited++;
        }
        assertEquals(4, limited);
    }
}
