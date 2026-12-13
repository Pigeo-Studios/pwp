package com.pwp.core.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pwp.core.CoreApplication;
import com.pwp.core.auth.AuthMiddleware;
import com.pwp.core.auth.LoginGuard;
import com.pwp.core.model.Player;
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
import org.mindrot.jbcrypt.BCrypt;

/**
 * Хвост проверки безопасности 13.12: {@code /auth/toggle-2fa} из сессии лаунчера выключал 2FA без пароля —
 * украденная сессия снимала второй фактор. Теперь сессия — только с текущим паролем; бот (ключ API) — как раньше.
 */
class Toggle2faPasswordTest {
    static final String OWNER = "aaaaaaaa-0000-0000-0000-000000000002";
    static final String PASSWORD = "right-pass-123";

    Javalin app;
    HttpClient http = HttpClient.newHttpClient();
    String base;
    final List<String> writes = new ArrayList<>();
    LoginGuard.Trust oldTrust;

    @BeforeEach
    void start() {
        LoginGuard.reset();
        Player owner = new Player();
        owner.uuid = OWNER;
        owner.nickname = "Alpha";
        owner.login = "Alpha";
        owner.telegramId = 42L;
        owner.passwordHash = BCrypt.hashpw(PASSWORD, BCrypt.gensalt(4));
        AuthController.byUuid = uuid -> OWNER.equals(uuid) ? owner : null;
        AuthController.twofaWrite = (uuid, on, ip) -> writes.add(uuid + ":" + on);
        oldTrust = LoginGuard.trust;
        LoginGuard.trust = (uuid, ip) -> false;
        app = Javalin.create(c -> {
            c.showJavalinBanner = false;
            GsonMapper.apply(c);
        });
        ApiErrors.install(app);
        // вместо базы сессий: заголовок теста говорит, кто пришёл — игрок (сессия лаунчера) или бот (ключ API)
        app.before("/api/*", ctx -> ctx.attribute(AuthMiddleware.AUTH_KIND,
                "bot".equals(ctx.header("X-Test-Kind")) ? "apiKey" : "session"));
        new AuthController(app, new CoreApplication.Config());
        app.start(0);
        base = "http://127.0.0.1:" + app.port();
    }

    @AfterEach
    void stop() {
        app.stop();
        AuthController.byUuid = com.pwp.core.db.PlayerRepository::findByUuid;
        LoginGuard.trust = oldTrust;
        LoginGuard.reset();
    }

    private String post(String kind, String body) throws Exception {
        HttpRequest r = HttpRequest.newBuilder(URI.create(base + "/api/v1/auth/toggle-2fa"))
                .header("Content-Type", "application/json")
                .header("X-Test-Kind", kind)
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        return http.send(r, HttpResponse.BodyHandlers.ofString()).body();
    }

    @Test
    void launcherSessionNeedsCurrentPassword() throws Exception {
        assertTrue(post("session", "{\"uuid\":\"" + OWNER + "\",\"enabled\":false}").contains("password required"));
        assertTrue(post("session", "{\"uuid\":\"" + OWNER + "\",\"enabled\":false,\"password\":\"guess-1234\"}")
                .contains("invalid password"));
        assertTrue(writes.isEmpty(), "без верного пароля 2FA не тронута");
        String ok = post("session", "{\"uuid\":\"" + OWNER + "\",\"enabled\":false,\"password\":\"" + PASSWORD + "\"}");
        assertTrue(ok.contains("\"success\":true"), ok);
        assertEquals(List.of(OWNER + ":false"), writes);
    }

    @Test
    void botKeepsWorkingWithoutPassword() throws Exception {
        String ok = post("bot", "{\"uuid\":\"" + OWNER + "\",\"enabled\":true}");
        assertTrue(ok.contains("\"success\":true"), ok);
        assertEquals(List.of(OWNER + ":true"), writes);
    }
}
