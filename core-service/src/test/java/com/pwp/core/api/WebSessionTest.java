package com.pwp.core.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pwp.core.CoreApplication;
import com.pwp.core.auth.AuthMiddleware;
import com.pwp.core.auth.WebAuth;
import com.pwp.core.db.AccountRepository;
import com.pwp.core.model.Player;
import io.javalin.Javalin;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Веб-сессия сайта (волна 2) без базы: вход (перебор упирается в паузу), обмен кода из лаунчера на cookie, отзыв,
 * чужой uuid в запросе не пролезает, запись без своего заголовка и с чужим Origin не проходит, CORS не открывает
 * cookie чужим сайтам.
 */
class WebSessionTest {
    static final String A = "aaaaaaaa-0000-0000-0000-000000000001";
    static final String B = "bbbbbbbb-0000-0000-0000-000000000002";

    /** Хранилище в памяти: токен → uuid, код → (вид, uuid, срок). */
    static final class MemStore implements WebAuth.Store {
        final Map<String, String> sessions = new ConcurrentHashMap<>();
        final Map<String, Object[]> codes = new ConcurrentHashMap<>();
        long next = 1;

        @Override
        public String create(String uuid, String ip, String agent, long now) {
            String t = AccountRepository.randomHex(32);
            sessions.put(t, uuid);
            return t;
        }

        @Override
        public WebAuth.Session find(String token, long now) {
            String u = sessions.get(token);
            return u == null ? null : new WebAuth.Session(next++, u);
        }

        @Override
        public void delete(String token) {
            sessions.remove(token);
        }

        @Override
        public String issue(String kind, String uuid, long ttlMs, long now) {
            String c = AccountRepository.randomHex(16);
            codes.put(c, new Object[] {kind, uuid, now + ttlMs});
            return c;
        }

        @Override
        public String redeem(String kind, String code, long now) {
            Object[] e = code == null ? null : codes.remove(code);
            if (e == null || !kind.equals(e[0]) || (long) e[2] <= now) return null;
            return (String) e[1];
        }
    }

    MemStore store;
    Javalin app;
    HttpClient http;
    String base;

    @BeforeEach
    void start() {
        store = new MemStore();
        WebAuth.configure(store, true);
        WebController.byUuid = uuid -> player(uuid);
        WebController.byLogin = login -> null; // такого логина нет: пароль не проверить
        CoreApplication.ApiConfig api = new CoreApplication.ApiConfig();
        app = Javalin.create(cfg -> {
            cfg.showJavalinBanner = false;
            cfg.bundledPlugins.enableCors(cors -> cors.addRule(h -> h.anyHost())); // как в CoreApplication
            GsonMapper.apply(cfg);
        });
        ApiErrors.install(app);
        app.before("/api/*", ctx -> AuthMiddleware.handle(ctx, api));
        new WebController(app);
        // ручки-зеркала: что видит обработчик /me как владельца запроса
        app.get("/api/v1/me/whoami", ctx -> ctx.result(WebAuth.uuid(ctx)));
        app.post("/api/v1/me/echo", ctx -> ctx.result(WebAuth.uuid(ctx)));
        app.start(0);
        http = HttpClient.newHttpClient();
        base = "http://127.0.0.1:" + app.port();
    }

    @AfterEach
    void stop() {
        app.stop();
        WebAuth.configure(WebAuth.DB, true);
    }

    static Player player(String uuid) {
        Player p = new Player();
        p.uuid = uuid;
        p.nickname = uuid.equals(A) ? "Alpha" : "Bravo";
        return p;
    }

    @Test
    void launcherCodeBecomesCookieOnceAndLogoutRevokes() throws Exception {
        String code = store.issue(AccountRepository.CODE_WEB, A, 60_000, System.currentTimeMillis());
        HttpResponse<String> r = post("/api/v1/web/exchange", "{\"code\":\"" + code + "\"}", null, true, null);
        assertTrue(r.body().contains("\"success\":true"), r.body());
        String setCookie = r.headers().firstValue("Set-Cookie").orElse("");
        assertTrue(setCookie.startsWith(WebAuth.COOKIE + "="), setCookie);
        assertTrue(setCookie.contains("HttpOnly") && setCookie.contains("SameSite=Strict") && setCookie.contains("Secure"),
                setCookie);
        String cookie = setCookie.substring(0, setCookie.indexOf(';'));

        assertEquals(A, get("/api/v1/me/whoami", cookie, null).body());

        // код одноразовый
        HttpResponse<String> again = post("/api/v1/web/exchange", "{\"code\":\"" + code + "\"}", null, true, null);
        assertTrue(again.body().contains("invalid or expired code"), again.body());
        // просроченный — тоже нет
        String old = store.issue(AccountRepository.CODE_WEB, A, -1, System.currentTimeMillis());
        assertTrue(post("/api/v1/web/exchange", "{\"code\":\"" + old + "\"}", null, true, null).body()
                .contains("invalid or expired code"));
        // код другого вида (привязка Telegram) на сайт не пускает
        String tg = store.issue(AccountRepository.CODE_TG, A, 60_000, System.currentTimeMillis());
        assertTrue(post("/api/v1/web/exchange", "{\"code\":\"" + tg + "\"}", null, true, null).body()
                .contains("invalid or expired code"));

        // выход: сессия закрыта в хранилище, cookie стёрта
        HttpResponse<String> out = post("/api/v1/web/logout", "{}", cookie, true, null);
        assertTrue(out.headers().firstValue("Set-Cookie").orElse("").contains("Max-Age=0"));
        assertEquals(401, get("/api/v1/me/whoami", cookie, null).statusCode());
    }

    @Test
    void foreignUuidInRequestIsIgnoredAndWritesNeedSameSite() throws Exception {
        String cookie = WebAuth.COOKIE + "=" + store.create(A, "", "", 0);
        // uuid в адресе и в теле — не владелец: обработчик видит uuid сессии
        assertEquals(A, get("/api/v1/me/whoami?uuid=" + B, cookie, null).body());
        assertEquals(A, post("/api/v1/me/echo", "{\"uuid\":\"" + B + "\"}", cookie, true, null).body());
        // без cookie — 401; поддельная cookie — 401
        assertEquals(401, get("/api/v1/me/whoami", null, null).statusCode());
        assertEquals(401, get("/api/v1/me/whoami", WebAuth.COOKIE + "=" + "f".repeat(64), null).statusCode());
        // запись без своего заголовка (форма чужого сайта) и с чужим Origin — 403
        assertEquals(403, post("/api/v1/me/echo", "{}", cookie, false, null).statusCode());
        assertEquals(403, post("/api/v1/me/echo", "{}", cookie, true, "https://evil.example").statusCode());
        assertEquals(200, post("/api/v1/me/echo", "{}", cookie, true, base).statusCode());
        // вход сайта — те же условия записи
        assertEquals(403, post("/api/v1/web/login", "{\"login\":\"x\",\"password\":\"y\"}", null, false, null).statusCode());
    }

    @Test
    void corsDoesNotShareCookieAnswersWithOtherSites() throws Exception {
        String cookie = WebAuth.COOKIE + "=" + store.create(A, "", "", 0);
        HttpResponse<String> r = get("/api/v1/me/whoami", cookie, "https://evil.example");
        String allow = r.headers().firstValue("Access-Control-Allow-Credentials").orElse("");
        assertNotEquals("true", allow, "ответ с cookie не отдаётся чужому сайту");
        String origin = r.headers().firstValue("Access-Control-Allow-Origin").orElse("");
        assertFalse(origin.equals("https://evil.example") && "true".equals(allow));
    }

    @Test
    void passwordGuessingHitsThePause() throws Exception {
        // ник по правилам (3–16 знаков): мусорный ник отсекается до счёта и паузы не получает
        String body = "{\"login\":\"NoSuch" + (System.nanoTime() % 1_000_000_000L) + "\",\"password\":\"wrong-password\"}";
        String last = "";
        for (int i = 0; i < 6; i++) last = post("/api/v1/web/login", body, null, true, null).body();
        assertTrue(last.contains("too many failed attempts"), last);
        assertNotNull(last);
    }

    private HttpResponse<String> get(String path, String cookie, String origin) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + path)).GET();
        if (cookie != null) b.header("Cookie", cookie);
        if (origin != null) b.header("Origin", origin);
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> post(String path, String json, String cookie, boolean header, String origin)
            throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + path))
                .POST(HttpRequest.BodyPublishers.ofString(json))
                .header("Content-Type", "application/json");
        if (cookie != null) b.header("Cookie", cookie);
        if (header) b.header(WebAuth.HEADER, "1");
        if (origin != null) b.header("Origin", origin);
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }
}
