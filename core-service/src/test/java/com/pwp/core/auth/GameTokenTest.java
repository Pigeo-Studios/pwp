package com.pwp.core.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pwp.core.CoreApplication;
import com.pwp.core.api.ApiErrors;
import com.pwp.core.api.AuthLibController;
import com.pwp.core.api.GsonMapper;
import com.pwp.core.model.Player;
import io.javalin.Javalin;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Игровой токен (волна 2) без базы: открывает authlib и только его — маршруты аккаунта ({@code /auth/*}), лаунчера и
 * кабинета ({@code /me}) не пускают ни с подписью, ни без; токен сессии аккаунта проходит authlib, пока настройка
 * {@code account.gameTokenOnly} выключена, и не проходит — когда включена.
 */
class GameTokenTest {
    static final String UUID_A = "aaaaaaaa-0000-0000-0000-000000000001";
    static final String GAME = "game-token-xyz";
    static final String ACCOUNT = "account-access-token";
    static final String SECRET = "session-hmac-secret";

    Javalin app;
    HttpClient http;
    String base;

    @BeforeEach
    void start() {
        GameTokens.gameToken = t -> GAME.equals(t) ? UUID_A : null; // auth_tokens
        GameTokens.accountToken = t -> ACCOUNT.equals(t) ? UUID_A : null; // sessions
        AuthMiddleware.secretByAccess = t -> ACCOUNT.equals(t) ? SECRET : null; // HMAC-секрет только у сессии
        AuthLibController.players = uuid -> {
            Player p = new Player();
            p.uuid = uuid;
            p.nickname = "Alpha";
            p.accountId = 1;
            return p;
        };
        GameTokens.configure(false);
        CoreApplication.ApiConfig api = new CoreApplication.ApiConfig();
        app = Javalin.create(cfg -> {
            cfg.showJavalinBanner = false;
            GsonMapper.apply(cfg);
        });
        ApiErrors.install(app);
        app.before("/api/*", ctx -> AuthMiddleware.handle(ctx, api));
        app.before("/authlib/*", ctx -> AuthMiddleware.handle(ctx, api));
        new AuthLibController(app, "");
        // ручки-заглушки: дошёл запрос до обработчика — значит, middleware пустил
        for (String p : new String[] {"/api/v1/auth/heartbeat", "/api/v1/auth/revoke-sessions", "/api/v1/launcher/server-token",
            "/api/v1/launcher/web-code"}) {
            app.post(p, ctx -> ctx.result("passed"));
        }
        app.get("/api/v1/launcher/progress", ctx -> ctx.result("passed"));
        app.get("/api/v1/me", ctx -> ctx.result("passed"));
        app.start(0);
        http = HttpClient.newHttpClient();
        base = "http://127.0.0.1:" + app.port();
    }

    @AfterEach
    void stop() {
        app.stop();
        GameTokens.configure(false);
        GameTokens.gameToken = com.pwp.core.db.PlayerRepository::findUuidByGameToken;
        GameTokens.accountToken = com.pwp.core.db.PlayerRepository::findUuidByAccessToken;
        AuthMiddleware.secretByAccess = com.pwp.core.db.PlayerRepository::findHmacSecretByAccessToken;
        AuthLibController.players = com.pwp.core.db.PlayerRepository::findByUuid;
    }

    @Test
    void gameTokenOpensAuthlibOnly() throws Exception {
        assertEquals(200, authenticate(GAME).statusCode());
        assertEquals(204, join(GAME).statusCode());
        // маршруты аккаунта и лаунчера: игровой токен в заголовке и в теле, подпись — любым секретом (настоящего у
        // владельца игрового токена нет) — не пускают
        for (String p : new String[] {"/api/v1/auth/heartbeat", "/api/v1/auth/revoke-sessions", "/api/v1/launcher/server-token",
            "/api/v1/launcher/web-code"}) {
            assertEquals(401, post(p, "{\"accessToken\":\"" + GAME + "\"}", GAME, SECRET).statusCode(), p);
            assertEquals(401, post(p, "{\"accessToken\":\"" + GAME + "\"}", null, GAME).statusCode(), p);
        }
        assertEquals(401, get("/api/v1/launcher/progress", GAME, SECRET).statusCode());
        // кабинет — только cookie веб-сессии
        assertEquals(401, get("/api/v1/me", GAME, SECRET).statusCode());
        // контроль: настоящая сессия лаунчера проходит middleware
        assertEquals(200, get("/api/v1/launcher/progress", ACCOUNT, SECRET).statusCode());
    }

    @Test
    void accountTokenPassesAuthlibUntilSettingIsOn() throws Exception {
        assertEquals(200, authenticate(ACCOUNT).statusCode(), "старый лаунчер входит, пока настройка выключена");
        assertEquals(204, join(ACCOUNT).statusCode());
        GameTokens.configure(true);
        assertEquals(403, authenticate(ACCOUNT).statusCode());
        assertEquals(403, join(ACCOUNT).statusCode());
        assertEquals(403, post("/authlib/authserver/refresh", "{\"accessToken\":\"" + ACCOUNT + "\"}", null, null).statusCode());
        assertEquals(403, post("/authlib/authserver/validate", "{\"accessToken\":\"" + ACCOUNT + "\"}", null, null).statusCode());
        assertEquals(200, authenticate(GAME).statusCode(), "игровой токен работает и с настройкой");
        assertNull(GameTokens.uuidFor("unknown"));
        assertTrue(GameTokens.gameTokenOnly());
    }

    private HttpResponse<String> authenticate(String token) throws Exception {
        return post("/authlib/authserver/authenticate",
                "{\"username\":\"Alpha\",\"password\":\"" + token + "\",\"clientToken\":\"c\"}", null, null);
    }

    private HttpResponse<String> join(String token) throws Exception {
        return post("/authlib/sessionserver/session/minecraft/join", "{\"accessToken\":\"" + token
                + "\",\"selectedProfile\":\"" + UUID_A.replace("-", "") + "\",\"serverId\":\"s" + System.nanoTime() + "\"}",
                null, null);
    }

    private HttpResponse<String> get(String path, String access, String secret) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + path)).GET();
        sign(b, path, access, secret);
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> post(String path, String json, String access, String secret) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + path))
                .POST(HttpRequest.BodyPublishers.ofString(json))
                .header("Content-Type", "application/json");
        sign(b, path, access, secret);
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    /** Подпись как у лаунчера: {@code X-PWP-Sign: ts:hex(HMAC-SHA256(secret, ts:path))}. */
    private static void sign(HttpRequest.Builder b, String path, String access, String secret) throws Exception {
        if (access != null) b.header("X-PWP-Access", access);
        if (secret == null) return;
        long ts = System.currentTimeMillis();
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        StringBuilder hex = new StringBuilder();
        for (byte x : mac.doFinal((ts + ":" + path).getBytes(StandardCharsets.UTF_8))) hex.append(String.format("%02x", x));
        b.header("X-PWP-Sign", ts + ":" + hex);
    }
}
