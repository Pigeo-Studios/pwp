package com.pwp.core.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pwp.api.security.AccountLimits;
import com.pwp.api.security.LoginLockout;
import com.pwp.core.CoreApplication;
import com.pwp.core.auth.Accounts;
import com.pwp.core.auth.AuthMiddleware;
import com.pwp.core.auth.LoginGuard;
import com.pwp.core.auth.RegistrationGate;
import com.pwp.core.auth.WebAuth;
import com.pwp.core.db.AccountRepository;
import com.pwp.core.model.Player;
import io.javalin.Javalin;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mindrot.jbcrypt.BCrypt;

/**
 * Проверка безопасности входа 13.12 — по тесту на находку, без базы: чужой не запирает хозяина (п. 1), мусорный ник
 * и большое тело не растят память (п. 2), закрытие входов и пароль на опасные действия кабинета (п. 3), одновременные
 * попытки и регистрации считаются честно (п. 4), код 2FA — один счёт и гаснет (п. 5).
 */
class SecurityReviewTest {
    static final String OWNER = "aaaaaaaa-0000-0000-0000-000000000001";
    static final String PASSWORD = "right-pass-123";
    static final String TRUSTED_IP = "10.9.9.9";

    WebSessionTest.MemStore store;
    Javalin app;
    HttpClient http;
    String base;
    Player owner;
    final List<String> closed = new ArrayList<>();
    final AtomicBoolean burned = new AtomicBoolean();
    LoginGuard.Trust oldTrust;
    LoginGuard.TwoFaCodes oldCodes;
    Accounts.Sessions oldSessions;

    @BeforeEach
    void start() {
        LoginGuard.reset();
        owner = new Player();
        owner.uuid = OWNER;
        owner.nickname = "Alpha";
        owner.login = "Alpha";
        owner.accountId = 7;
        owner.passwordHash = BCrypt.hashpw(PASSWORD, BCrypt.gensalt(4));
        owner.privacyPolicyAccepted = false; // верный пароль упирается в «согласие» — без базы видно, что пароль принят

        store = new WebSessionTest.MemStore();
        WebAuth.configure(store, true);
        WebController.byUuid = uuid -> OWNER.equals(uuid) ? owner : null;
        WebController.byLogin = login -> "alpha".equalsIgnoreCase(login.trim()) ? owner : null;
        AuthController.byLogin = WebController.byLogin::find;
        MeController.byUuid = uuid -> OWNER.equals(uuid) ? owner : null;
        oldTrust = LoginGuard.trust;
        LoginGuard.trust = (uuid, ip) -> TRUSTED_IP.equals(ip);
        oldCodes = LoginGuard.codes;
        LoginGuard.codes = new LoginGuard.TwoFaCodes() {
            @Override
            public String issue(String uuid, String ip) {
                burned.set(false);
                return "123456";
            }

            @Override
            public boolean validate(String uuid, String code) {
                return !burned.get() && "123456".equals(code);
            }

            @Override
            public void burn(String uuid) {
                burned.set(true);
            }
        };
        oldSessions = Accounts.sessions;
        Accounts.sessions = new Accounts.Sessions() {
            @Override
            public int launcher(String uuid, String keepToken) {
                closed.add("launcher:" + uuid + ":" + keepToken);
                return 1;
            }

            @Override
            public int web(String uuid, long keepId) {
                closed.add("web:" + uuid + ":" + keepId);
                return 1;
            }

            @Override
            public void tokens(long accountId) {
                closed.add("tokens:" + accountId);
            }
        };

        CoreApplication.Config cfg = new CoreApplication.Config();
        app = Javalin.create(c -> {
            c.showJavalinBanner = false;
            GsonMapper.apply(c);
        });
        ApiErrors.install(app);
        app.before("/api/*", ctx -> AuthMiddleware.handle(ctx, cfg.api));
        new WebController(app);
        new MeController(app);
        new AuthController(app, cfg);
        app.start(0);
        http = HttpClient.newHttpClient();
        base = "http://127.0.0.1:" + app.port();
    }

    @AfterEach
    void stop() {
        app.stop();
        WebAuth.configure(WebAuth.DB, true);
        LoginGuard.trust = oldTrust;
        LoginGuard.codes = oldCodes;
        LoginGuard.MAX_KEYS = 20_000;
        Accounts.sessions = oldSessions;
        WebController.byUuid = com.pwp.core.db.PlayerRepository::findByUuid;
        WebController.byLogin = com.pwp.core.db.PlayerRepository::findByLogin;
        MeController.byUuid = com.pwp.core.db.PlayerRepository::findByUuid;
        AuthController.byLogin = com.pwp.core.db.PlayerRepository::findByLogin;
        LoginGuard.reset();
    }

    // ── п. 1 ──

    @Test
    void strangerFailsFromManyAddressesOwnerStillGetsIn() throws Exception {
        String wrong = "{\"login\":\"Alpha\",\"password\":\"wrong-password\"}";
        for (int ip = 1; ip <= 6; ip++) {
            for (int i = 0; i < 7; i++) web("/api/v1/web/login", wrong, "10.0.0." + ip, null);
        }
        // чужой со своего адреса — в паузе
        assertTrue(web("/api/v1/web/login", wrong, "10.0.0.1", null).body().contains("too many failed attempts"));
        // хозяин с доверенного адреса: пароль проверен и принят (дальше — галочка согласия)
        String ok = "{\"login\":\"Alpha\",\"password\":\"" + PASSWORD + "\"}";
        String body = web("/api/v1/web/login", ok, TRUSTED_IP, null).body();
        assertTrue(body.contains("privacy policy not accepted"), body);
        // и в лаунчер: тот же счёт
        body = post("/api/v1/auth/login", ok, TRUSTED_IP).body();
        assertTrue(body.contains("privacy policy not accepted"), body);
        // с нового адреса — мягкая пауза аккаунта, короткая
        assertTrue(web("/api/v1/web/login", ok, "10.7.7.7", null).body().contains("too many failed attempts"));
    }

    // ── п. 2 ──

    @Test
    void junkLoginsDoNotGrowMemoryAndBigBodiesAreRefused() throws Exception {
        for (int i = 0; i < 50; i++) {
            String junk = "x".repeat(200) + i;
            String r = web("/api/v1/web/login", "{\"login\":\"" + junk + "\",\"password\":\"p\"}", "10.1.0." + i, null).body();
            assertTrue(r.contains("invalid login or password"), r);
            post("/api/v1/auth/login", "{\"login\":\"" + junk + "\",\"password\":\"p\"}", "10.2.0." + i);
        }
        assertEquals(0, LoginGuard.keys(), "мусорный ник не заводит ключей");
        String big = "{\"login\":\"Alpha\",\"password\":\"" + "x".repeat(40_000) + "\"}";
        assertEquals(413, web("/api/v1/web/login", big, "10.3.0.1", null).statusCode());
        assertEquals(413, post("/api/v1/auth/login", big, "10.3.0.1").statusCode());
        assertEquals(413, post("/api/v1/account/register", big, "10.3.0.1").statusCode());
    }

    @Test
    void lockoutMemoryIsBoundedByEviction() throws Exception {
        LoginGuard.MAX_KEYS = 40;
        for (int i = 0; i < 60; i++) {
            web("/api/v1/web/login", "{\"login\":\"Nick" + i + "\",\"password\":\"wrong-password\"}", "10.4.0." + i, null);
        }
        assertTrue(LoginGuard.keys() <= 40, String.valueOf(LoginGuard.keys()));
    }

    // ── п. 3 ──

    @Test
    void cabinetDangerousActionsNeedPasswordAndCloseEverything() throws Exception {
        owner.telegramId = null;
        String cookie = signIn();
        // без пароля — отказ: выключить 2FA, привязать Telegram, «выйти везде»
        owner.telegramId = 42L;
        owner.launcher2faEnabled = true;
        assertTrue(web("/api/v1/me/2fa", "{\"enabled\":false}", "10.5.0.1", cookie).body().contains("password required"));
        assertTrue(web("/api/v1/me/2fa", "{\"enabled\":false,\"password\":\"nope-nope\"}", "10.5.0.1", cookie).body()
                .contains("invalid login or password"));
        owner.telegramId = null;
        assertTrue(web("/api/v1/me/telegram", "{}", "10.5.0.1", cookie).body().contains("password required"));
        assertTrue(web("/api/v1/me/sessions/revoke-all", "{}", "10.5.0.1", cookie).body().contains("password required"));
        assertTrue(closed.isEmpty(), closed.toString());
        // с паролем «выйти везде» закрывает лаунчер, сайт (кроме этой вкладки) и игровые токены — одной функцией
        web("/api/v1/me/sessions/revoke-all", "{\"password\":\"" + PASSWORD + "\"}", "10.5.0.1", cookie);
        assertEquals(3, closed.size(), closed.toString());
        assertTrue(closed.get(0).startsWith("launcher:" + OWNER + ":null"), closed.toString());
        assertTrue(closed.get(1).startsWith("web:" + OWNER + ":"), closed.toString());
        assertEquals("tokens:7", closed.get(2));
    }

    // ── п. 4 ──

    @Test
    void parallelGuessesAreCountedBeforeTheCheck() throws Exception {
        String wrong = "{\"login\":\"Alpha\",\"password\":\"wrong-password\"}";
        ExecutorService pool = Executors.newFixedThreadPool(16);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<String>> all = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            all.add(pool.submit(() -> {
                go.await();
                return web("/api/v1/web/login", wrong, "10.6.0.1", null).body();
            }));
        }
        go.countDown();
        int checked = 0;
        for (Future<String> f : all) if (f.get(30, TimeUnit.SECONDS).contains("invalid login or password")) checked++;
        pool.shutdown();
        assertEquals(LoginLockout.FREE_FAILS, checked, "пароль проверен ровно столько раз, сколько пускает правило");
    }

    @Test
    void parallelRegistrationsFromOneAddressRespectTheLimit() throws Exception {
        AtomicInteger inDb = new AtomicInteger(); // запись в базу — после брони
        RegistrationGate gate = new RegistrationGate(new RegistrationGate.Counts() {
            @Override
            public int ipHour(String ip) {
                return inDb.get();
            }

            @Override
            public int ipDay(String ip) {
                return inDb.get();
            }

            @Override
            public int device(String hwid) {
                return 0;
            }
        });
        AccountLimits.Limits limits = new AccountLimits.Limits(3, 10, 0);
        ExecutorService pool = Executors.newFixedThreadPool(16);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<Boolean>> all = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            all.add(pool.submit(() -> {
                go.await();
                RegistrationGate.Ticket[] t = new RegistrationGate.Ticket[1];
                if (gate.reserve("1.2.3.4", "", limits, t) != null) return false;
                Thread.sleep(20); // «bcrypt»
                inDb.incrementAndGet();
                gate.release(t[0]);
                return true;
            }));
        }
        go.countDown();
        int created = 0;
        for (Future<Boolean> f : all) if (f.get(30, TimeUnit.SECONDS)) created++;
        pool.shutdown();
        assertEquals(3, created);
    }

    // ── п. 5 ──

    @Test
    void twoFaHasOneCounterAndCodeBurns() throws Exception {
        LoginGuard.issue2fa(OWNER, "10.8.0.1");
        String[] variants = {OWNER, OWNER.toUpperCase(), "  " + OWNER + " "};
        for (String u : variants) {
            String r = web("/api/v1/web/verify-2fa", "{\"uuid\":\"" + u + "\",\"code\":\"000000\"}", "10.8.0.1", null).body();
            assertTrue(r.contains("invalid or expired code"), r);
        }
        for (int i = 0; i < 2; i++) { // лаунчер — тот же счёт
            String r = post("/api/v1/auth/verify-2fa", "{\"uuid\":\" " + OWNER + "\",\"code\":\"111111\"}", "10.8.0.2").body();
            assertTrue(r.contains("invalid or expired code"), r);
        }
        assertTrue(burned.get(), "после пяти неверных код погашен");
        String r = web("/api/v1/web/verify-2fa", "{\"uuid\":\"" + OWNER + "\",\"code\":\"123456\"}", "10.8.0.1", null).body();
        assertTrue(r.contains("invalid or expired code"), r);
        // новый код — счёт с нуля
        LoginGuard.issue2fa(OWNER, "10.8.0.1");
        assertFalse(burned.get());
        assertTrue(LoginGuard.check2fa(OWNER, "123456"));
    }

    // ── помощники ──

    private String signIn() throws Exception {
        String code = store.issue(AccountRepository.CODE_WEB, OWNER, 60_000, System.currentTimeMillis());
        HttpResponse<String> r = web("/api/v1/web/exchange", "{\"code\":\"" + code + "\"}", "10.5.0.1", null);
        String setCookie = r.headers().firstValue("Set-Cookie").orElse("");
        assertTrue(setCookie.startsWith(WebAuth.COOKIE + "="), r.body());
        return setCookie.substring(0, setCookie.indexOf(';'));
    }

    /** Запрос сайта: свой заголовок, адрес клиента — через X-Forwarded-For (core за прокси). */
    private HttpResponse<String> web(String path, String json, String ip, String cookie) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + path))
                .POST(HttpRequest.BodyPublishers.ofString(json))
                .header("Content-Type", "application/json")
                .header(WebAuth.HEADER, "1")
                .header("X-Forwarded-For", ip);
        if (cookie != null) b.header("Cookie", cookie);
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    /** Запрос лаунчера (публичные пути входа). */
    private HttpResponse<String> post(String path, String json, String ip) throws Exception {
        HttpRequest b = HttpRequest.newBuilder(URI.create(base + path))
                .POST(HttpRequest.BodyPublishers.ofString(json))
                .header("Content-Type", "application/json")
                .header("X-Forwarded-For", ip)
                .build();
        return http.send(b, HttpResponse.BodyHandlers.ofString());
    }
}
