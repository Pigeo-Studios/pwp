package com.pwp.core;

import com.pwp.core.api.*;
import com.pwp.core.auth.AuthMiddleware;
import com.pwp.core.db.DatabaseManager;
import io.javalin.Javalin;
import org.slf4j.Logger;
import java.sql.Statement;
import org.slf4j.LoggerFactory;

import java.io.FileReader;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.List;

public class CoreApplication {

    private static final Logger log = LoggerFactory.getLogger(CoreApplication.class);

    public static Config config;

    public static String projectVersion = "dev";
    public static String projectCommit = "unknown";
    public static String projectDate = "";
    public static String projectChangelog = "";

    public static void main(String[] args) {
        log.info("Starting PWP Core Service...");

        loadConfig(args.length > 0 ? args[0] : "config.json");
        loadVersion();

        DatabaseManager.init(config.database);

        // Cleanup просроченных токенов при старте
        cleanupExpiredTokens();
        // И раз в час. Поток — daemon с именем, как у прочих фоновых пулов core (PartyHub, BackupService): пул без
        // фабрики давал безымянный не-daemon поток, который держал JVM после остановки сервера
        java.util.concurrent.Executors.newSingleThreadScheduledExecutor(r -> {
                    Thread t = new Thread(r, "token-cleanup");
                    t.setDaemon(true);
                    return t;
                })
            .scheduleAtFixedRate(() -> cleanupExpiredTokens(), 1, 1, java.util.concurrent.TimeUnit.HOURS);
        // автопередача главы неактивного клана (docs/CLAN_ROLES_PLAN.md §1.3), раз в час
        com.pwp.core.db.ClanSuccessionJob.start();

        int port = config.server.port;
        String host = config.server.host == null || config.server.host.isBlank() ? "127.0.0.1" : config.server.host;
        // На loopback дополнительно слушаем ::1: клиенты с "localhost" (Java на Windows -> IPv6) иначе
        // получали connection refused (инцидент 18.11.2026). Только если IPv6 loopback есть на машине.
        boolean alsoV6 = host.equals("127.0.0.1") && ipv6LoopbackUsable();
        Javalin app = Javalin.create(cfg -> {
            if (alsoV6) {
                // Javalin создаёт свой коннектор host:port ТОЛЬКО если других нет: добавив лишь ::1, мы
                // теряли 127.0.0.1 (инцидент 19.11.2026: core слушал только [::1], моды и стенд не видели его).
                // Поэтому при двух адресах объявляем оба коннектора явно.
                for (String h : new String[] {host, "::1"}) {
                    cfg.jetty.addConnector((server, httpConfig) -> {
                        var c = new org.eclipse.jetty.server.ServerConnector(
                                server, new org.eclipse.jetty.server.HttpConnectionFactory(httpConfig));
                        c.setHost(h);
                        c.setPort(port);
                        return c;
                    });
                }
            }
            cfg.showJavalinBanner = false;
            cfg.http.maxRequestSize = 64L * 1024 * 1024; // скриншоты (base64 BMP ~ 10 МБ)
            cfg.bundledPlugins.enableCors(cors -> cors.addRule(http -> http.anyHost()));
            com.pwp.core.api.GsonMapper.apply(cfg);
        });

        com.pwp.core.api.ApiErrors.install(app); // один формат ошибки {success:false,error} на /api/*
        com.pwp.core.metrics.Metrics.install(app); // замер времени — до авторизации, чтобы считать и отказы
        app.before("/api/*", ctx -> AuthMiddleware.handle(ctx, config.api));
        app.before("/authlib/*", AuthMiddleware::authlib); // тело — килобайты, лимит частоты по адресу
        // дашборд: сама страница данных не содержит, данные — /api/v1/admin/metrics по токену админа
        // сайт (этап 13): главная — публичные страницы на /api/v1/public, /admin/moderation — жалобы/баны/бэкап
        // (ключ вводится на странице, права — тот же verifyAdmin у /api/v1/admin/*)
        if (config.site == null || config.site.enabled) {
            app.get("/", ctx -> serveResource(ctx, "/site/index.html"));
            app.get("/admin/moderation", ctx -> serveResource(ctx, "/site/admin.html"));
        }
        app.get("/admin/dashboard", ctx -> {
            try (var in = CoreApplication.class.getResourceAsStream("/dashboard.html")) {
                ctx.contentType("text/html; charset=utf-8").result(in == null ? "no dashboard" : new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
            }
        });
        // /api/v1/admin/* пропускается AuthMiddleware как «публичный» (веб/лаунчер-админы ходят
        // Bearer-сессией без HMAC), поэтому право проверяется здесь — ДЛЯ ВСЕХ маршрутов сразу.
        // Раньше verifyAdmin вызывал каждый хэндлер сам, и find-user/set-role/audit были открыты анонимно.
        app.before("/api/v1/admin/*", ctx -> {
            if (ctx.method() == io.javalin.http.HandlerType.OPTIONS) return; // CORS preflight
            com.pwp.core.api.AdminController.verifyAdmin(ctx);
        });

        // повтор записи матча/наград с тем же Idempotency-Key — сохранённый ответ, без второго начисления
        com.pwp.core.api.Idempotency.install(app, new com.pwp.core.db.IdempotencyRepository());

        app.get("/api/v1/health", ctx -> ctx.json(java.util.Map.of("status", "ok")));
        // какие миграции не применились при старте (пусто — схема полная); права — verifyAdmin выше
        app.get("/api/v1/admin/schema", ctx -> ctx.json(com.pwp.core.model.ApiResponse.ok(
                java.util.Map.of("problems", com.pwp.core.db.DatabaseManager.schemaProblems()))));
        app.get("/api/v1/version", ctx -> ctx.json(java.util.Map.of(
            "launcher", projectVersion,
            "server", projectVersion,
            "manifest", "1",
            "maintenance", false
        )));

        new PlayerController(app, config);
        new CurrencyController(app);
        new XpController(app);
        new CosmeticsController(app);
        new MatchController(app);
        new ShopController(app);
        new DonationController(app);
        new com.pwp.core.support.SupportController(app); // «Поддержка PWP» (docs/SUPPORT.md)
        new SkinController(app);
        new SkinV2Controller(app);
        new CaseController(app);
        new RankController(app);
        new RewardController(app);
        new KitController(app);
        new FactionVehicleController(app);
        new DivisionController(app);
        new VoiceMuteController(app);
        new com.pwp.core.api.ChatMuteController(app);
        new com.pwp.core.api.PartyController(app);
        new AuthController(app, config);
        new com.pwp.core.api.AccountController(app); // аккаунт без Telegram (волна 2)
        // вход на сайт и личный кабинет (волна 2): cookie веб-сессии — Secure по настройке account.cookieSecure
        com.pwp.core.auth.GameTokens.configure(config.account == null || config.account.gameTokenOnly);
        com.pwp.core.auth.WebAuth.configure(com.pwp.core.auth.WebAuth.DB,
                config.account == null || config.account.cookieSecure);
        new com.pwp.core.api.WebController(app);
        new com.pwp.core.api.MeController(app);
        com.pwp.core.api.LauncherSocial.register(app); // «Сообщество» лаунчера (волна 3Б K)
        new AdminController(app);
        new NetworkController(app);
        new LauncherController(app);
        new AnticheatController(app);
        new AuthLibController(app, config.server.publicHost);
        new HWIDBanController(app);
        new MatchPolicyController(app);
        new MapLayoutController(app);
        new SecurityController(app, config);
        new CommunityController(app);
        new ReportController(app);
        new ClanController(app); // кланы (docs/SOCIAL_PLAN.md)
        new TournamentController(app); // турниры (docs/SOCIAL_PLAN.md)
        new com.pwp.core.api.SocialController(app); // друзья, ЛС, настройки сообщества (docs/SOCIAL_PLAN.md §6)
        new PublicController(app);
        new SiteController(app); // гайды, матч, топ за период, превью для шаринга (docs/SITE_BOTS_PLAN.md)
        new NewsController(app);
        new ProgressController(app);
        new com.pwp.core.api.CosmeticAdminController(app); // этап 8: Арсенал, выдача косметики админом
        new com.pwp.core.holiday.HolidayController(app); // праздничные события (docs/HOLIDAY_EVENTS_PLAN.md)
        new com.pwp.core.staff.StaffController(app); // персонал: права, журнал, заметки (docs/STAFF_PLAN.md)
        com.pwp.core.staff.StaffController.install(app);
        new com.pwp.core.staff.GrantController(app); // выдача без кода: каталог, выдать/забрать, «Создать»
        // праздник — единственный источник: события core в БД (HolidayService), GET /api/v1/public/season — там же;
        // рост общей цели — событие season через EventHub, начало и конец праздника — EventWatch
        com.pwp.core.holiday.HolidayService.publisher = com.pwp.core.events.EventHub.INSTANCE::publish;
        // лаунчер 5.1: живые события (SSE) — новости, обновления, «Сбор на бой», бой, ответы поддержки
        var events = new com.pwp.core.events.EventsController(app, com.pwp.core.events.EventHub.INSTANCE,
                com.pwp.core.auth.ClientIp::of,
                () -> {
                    var state = com.pwp.core.events.EventWatch.snapshot(com.pwp.core.api.NetworkController.publicSeeding());
                    state.put("season", com.pwp.core.holiday.HolidayService.activeSeasonId(System.currentTimeMillis()));
                    return state;
                },
                ctx -> ctx.attribute(AuthMiddleware.SESSION_UUID), com.pwp.core.events.EventsController.PING_MS);
        var eventWatch = new com.pwp.core.events.EventWatch(com.pwp.core.events.EventHub.INSTANCE,
                com.pwp.core.api.NetworkController::publicSeeding,
                com.pwp.core.api.LauncherController::manifestSignature, System::currentTimeMillis)
                .withSeason(() -> com.pwp.core.holiday.HolidayService.activeSeasonId(System.currentTimeMillis())).start();
        com.pwp.core.backup.BackupService.start(config.backup, config.database);

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            log.info("Shutting down Core Service...");
            eventWatch.stop();
            events.stop();
            app.stop();
            DatabaseManager.shutdown();
        }));

        app.start(host, port);
        log.info("PWP Core Service running on {}:{}{}", host, port, alsoV6 ? " (+ [::1])" : "");
    }

    private static void loadVersion() {
        // файлы пишет сборка (writeVersionFiles), на VPS их кладёт upload.ps1; нет файла — не ошибка, берём из git
        projectVersion = readOr("version.txt", projectVersion);
        projectCommit = readOr("commit.txt", projectCommit);
        try {
            java.nio.file.Path changelog = Paths.get("changelog.txt");
            if (Files.exists(changelog)) {
                List<String> lines = Files.readAllLines(changelog);
                projectChangelog = String.join("\n", lines);
                if (!lines.isEmpty()) projectDate = lines.get(0).replaceAll(".*\\(|\\).*", "").trim();
            }
        } catch (java.io.IOException e) {
            log.warn("changelog.txt не прочитан: {}", e.getMessage());
        }
        if (projectVersion.equals("dev")) projectVersion = gitOr(projectVersion, "git", "describe", "--tags", "--always");
        if (projectCommit.equals("unknown")) projectCommit = gitOr(projectCommit, "git", "rev-parse", "--short", "HEAD");
        if (projectChangelog.isEmpty()) {
            projectChangelog = gitOr("", "git", "log", "--oneline", "--no-decorate", "-10");
            if (!projectChangelog.isEmpty()) {
                projectDate = projectChangelog.lines().findFirst().orElse("").replaceAll(".*\\(|\\).*", "").trim();
            }
        }
        log.info("Version: {} (commit {})", projectVersion, projectCommit);
    }

    /**
     * Первая строка вывода команды (без git или вне репозитория — пустая строка, не null). Раньше {@code "… 2>nul"}
     * уходило git'у аргументом, а пустой вывод давал NPE и три стека в логе на каждом старте VPS.
     */
    private static String readOr(String file, String fallback) {
        java.nio.file.Path f = Paths.get(file);
        if (!Files.exists(f)) return fallback;
        try {
            String v = Files.readString(f).trim();
            return v.isEmpty() ? fallback : v;
        } catch (java.io.IOException e) {
            log.warn("{} не прочитан: {}", file, e.getMessage());
            return fallback;
        }
    }

    private static String gitOr(String fallback, String... cmd) {
        try {
            String v = exec(cmd).trim();
            return v.isEmpty() ? fallback : v;
        } catch (Exception e) {
            log.debug("{} недоступен: {}", String.join(" ", cmd), e.getMessage());
            return fallback;
        }
    }

    private static String exec(String... cmd) throws Exception {
        var pb = new ProcessBuilder(cmd)
                .directory(Paths.get(".").toAbsolutePath().getParent().toFile())
                .redirectError(ProcessBuilder.Redirect.DISCARD);
        var proc = pb.start();
        try (var reader = new java.io.BufferedReader(new java.io.InputStreamReader(proc.getInputStream()))) {
            String line = reader.readLine();
            return line == null ? "" : line;
        } finally {
            if (!proc.waitFor(5, java.util.concurrent.TimeUnit.SECONDS)) proc.destroyForcibly();
        }
    }

    private static void serveResource(io.javalin.http.Context ctx, String path) throws java.io.IOException {
        try (var in = CoreApplication.class.getResourceAsStream(path)) {
            if (in == null) {
                ctx.status(404).result("not found");
                return;
            }
            ctx.header("X-Content-Type-Options", "nosniff");
            ctx.header("Referrer-Policy", "same-origin");
            // скрипты и стили страниц — свои, встроенные; чужих скриптов, фреймов и отправки форм наружу нет.
            // Картинки новостей — любые https, шрифты — Google Fonts (docs/SITE_CONTENT.md)
            ctx.header(
                    "Content-Security-Policy",
                    "default-src 'self'; script-src 'self' 'unsafe-inline'; "
                            + "style-src 'self' 'unsafe-inline' https://fonts.googleapis.com; "
                            + "font-src 'self' https://fonts.gstatic.com; img-src 'self' data: blob: https:; "
                            + "connect-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'self'; "
                            + "object-src 'none'");
            ctx.header("X-Frame-Options", "DENY");
            ctx.contentType("text/html; charset=utf-8")
                    .result(new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
        }
    }

    private static void loadConfig(String path) {
        // Search order: explicit path -> cwd -> next to the JAR (../.. from build/libs)
        List<java.nio.file.Path> candidates = new java.util.ArrayList<>();
        try { candidates.add(Paths.get(path)); } catch (Exception ignored) { log.warn("CoreApplication.loadConfig: исключение", ignored); }
        try {
            java.io.File jar = new java.io.File(
                CoreApplication.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            java.nio.file.Path dir = jar.isDirectory() ? jar.toPath() : jar.toPath().getParent();
            candidates.add(dir.resolve("config.json"));
            candidates.add(dir.getParent().resolve("config.json"));
            candidates.add(dir.getParent().getParent().resolve("config.json"));
        } catch (Exception ignored) { log.warn("CoreApplication.loadConfig: исключение", ignored); }

        for (java.nio.file.Path c : candidates) {
            if (!Files.exists(c)) continue;
            try (FileReader reader = new FileReader(c.toFile())) {
                config = new com.google.gson.Gson().fromJson(reader, Config.class);
                log.info("Loaded config from {}", c);
                return;
            } catch (Exception e) {
                log.warn("Could not parse config '{}': {}", c, e.getMessage());
            }
        }
        log.warn("Could not load config file '{}', using defaults", path);
        config = new Config();
    }

    public static class Config {
        public ServerConfig server = new ServerConfig();
        public DatabaseConfig database = new DatabaseConfig();
        public ApiConfig api = new ApiConfig();
        public LoggingConfig logging = new LoggingConfig();
        public LauncherConfig launcher = new LauncherConfig();
        public AnticheatConfig anticheat = new AnticheatConfig();
        public BackupConfig backup = new BackupConfig();
        public SiteConfig site = new SiteConfig();
        public BetaConfig beta = new BetaConfig();
        public BotsConfig bots = new BotsConfig();
        public AccountConfig account = new AccountConfig();
    }

    /**
     * Аккаунт вне лаунчера (docs/LAUNCH_PROGRAM.md, волна 2). {@code openRegistration} — регистрация на сайте и в
     * лаунчере без Telegram (бот остаётся вторым путём). Лимиты новых аккаунтов — с IP за час/сутки и на устройство
     * (HWID: регистрация из лаунчера и вход в игру), 0 — без лимита; правило — pwp-logic {@code AccountLimits}.
     * {@code cookieSecure} — cookie веб-сессии только по HTTPS (за Caddy); выключать только на стенде без HTTPS, где
     * браузер не считает адрес безопасным (127.0.0.1 и localhost — считает).
     */
    public static class AccountConfig {
        public boolean openRegistration = true;
        public int perIpHour = com.pwp.api.security.AccountLimits.DEFAULT_PER_IP_HOUR;
        public int perIpDay = com.pwp.api.security.AccountLimits.DEFAULT_PER_IP_DAY;
        public int perDevice = com.pwp.api.security.AccountLimits.DEFAULT_PER_DEVICE;
        public boolean cookieSecure = true;
        /**
         * true (по умолчанию с 13.12) — authlib принимает только игровой токен ({@code GameTokens}): лаунчер 5.0 от
         * 13.12 отдаёт игре его. false — и токен сессии аккаунта (лаунчеры до 13.12; токен виден в аргументах игры).
         */
        public boolean gameTokenOnly = true;
        /**
         * Защита регистрации на сайте и в лаунчере от ботов — сложность задачи {@code RegistrationPow} (бит нулей
         * SHA-256, до 24); 0 — без задачи (старые лаунчеры без неё не зарегистрируют).
         */
        public int powBits = com.pwp.api.security.RegistrationPow.DEFAULT_BITS;

        public com.pwp.api.security.AccountLimits.Limits limits() {
            return new com.pwp.api.security.AccountLimits.Limits(perIpHour, perIpDay, perDevice);
        }
    }

    /**
     * Боты ({@code bots/}): {@code commandsDir} — папка команд Telegram-бота ({@code bots/<COMMANDS_DIR>}), куда core
     * кладёт сообщения игрокам (код 2FA, вход с нового IP, бан). Пусто — {@code PWP_BOTS_COMMANDS_DIR} или
     * {@code ../bots/commands} от рабочей папки core ({@code com.pwp.core.bots.BotOutbox}).
     */
    public static class BotsConfig {
        public String commandsDir = "";
    }

    /**
     * Закрытая бета (этап 6): {@code founderUntil} — последний день беты {@code yyyy-MM-dd} (по Москве, включительно);
     * пока не прошёл, каждый сыгравший матч получает титул «Основатель» ({@code FounderAward}). Пусто — не выдаётся.
     */
    public static class BetaConfig {
        public String founderUntil = "";
    }

    /** Античит-конфигурация. Пустой p5Secret = P5 выключен (fail-open). */
    public static class AnticheatConfig {
        public String p5Secret = "";
        public boolean p5Enforce = false;
        public int banSeverity = 100;
        public int heartbeatTimeoutSec = 60;
        /**
         * «Только через лаунчер» (docs/LAUNCH_PROGRAM.md, решение 1): ban-check отдаёт серверу состояние сессии
         * лаунчера игрока, сервер кикает без живой сессии (правило — pwp-logic {@code LauncherPresence}). Выключено —
         * локальный стенд и Prism-клиент входят как раньше; на боевом сервере включить.
         */
        public boolean requireLauncher = false;
        /**
         * Файлы игры не совпали с манифестом (детект {@code unknown-mod}/{@code tampered-mod} из {@code /files}) —
         * сессия лаунчера отзывается, сервер кикает «файлы игры изменены». Пустой манифест — ничего не проверяется.
         */
        public boolean enforceFiles = false;
        public String screenshotDir = "C:/Users/maska/OneDrive/Desktop/PWP-Server/anticheat-screenshots";
        public String artifactsDir = "C:/Users/maska/OneDrive/Desktop/Pwpfiles/anticheat";
    }

    /**
     * Сайт (этап 13): ссылки на главной ({@code GET /api/v1/public/site}). Пустое — кнопка не показывается. По умолчанию —
     * те же ссылки, что раздаёт Telegram-бот; {@code botUrl} (бот регистрации, {@code https://t.me/<имя>}) вписывает
     * владелец. {@code schedule} — текст расписания на главной, пусто — сайт пишет расписание шедулера по умолчанию.
     */
    public static class SiteConfig {
        public boolean enabled = true;
        public String launcherUrl = "https://github.com/Pigeo-Studios/Pwpfiles/releases/latest";
        public String discordUrl = "https://discord.gg/f7tTWRGvje";
        public String telegramUrl = "https://t.me/PROJECTWARFAREPIGEO";
        public String botUrl = "";
        /** Страница сбора «Поддержать PWP» (сервис подписок; {@code docs/SUPPORT.md}); пусто — кнопки нет. */
        public String supportUrl = "";
        public String schedule = "";
        /** Адрес сайта для страниц-превью {@code /p/<ник>} (Open Graph): {@code https://…}; пусто — из запроса. */
        public String url = "";
    }

    /** Ночной бэкап БД (этап 10a). mysqldump пусто — ищется XAMPP, затем mysqldump/mariadb-dump в PATH. */
    public static class BackupConfig {
        public boolean enabled = true;
        public String dir = "backups";
        public String mysqldump = "";
        public int hour = 4;
        public int keepDays = 14;
        public int keepMin = 3;
    }

    public static class LauncherConfig {
        public String filesDir = "C:/Users/maska/OneDrive/Desktop/SERVER";
        public String downloadBaseUrl = "/launcher/files";
    }

    public static class ServerConfig {
        public int port = 8080;
        public String host = "127.0.0.1";
        /**
         * Публичный адрес сервера (домен без схемы и порта): с него клиент берёт скины ({@code AuthLibController}).
         * Тот же, что {@code publicHost} в {@code pwp-server.json} модов.
         */
        public String publicHost = com.pwp.api.net.ServerHosts.DEFAULT_PUBLIC_HOST;
    }

    public static class DatabaseConfig {
        public String host = "127.0.0.1";
        public int port = 3306;
        public String name = "pwp_core";
        public String user = "root";
        public String password = "";
        public int poolSize = 10;
        public long maxLifetimeMs = 1800000;
    }

    private static void cleanupExpiredTokens() {
        try (java.sql.Connection c = DatabaseManager.getConnection();
             var ps = c.prepareStatement("DELETE FROM auth_tokens WHERE expires_at < NOW()")) {
            int deleted = ps.executeUpdate();
            if (deleted > 0) log.info("Cleaned up {} expired auth tokens", deleted);
        } catch (Exception e) {
            log.warn("Failed to cleanup expired auth tokens: {}", e.getMessage());
        }
        try (java.sql.Connection c = DatabaseManager.getConnection();
             var ps = c.prepareStatement("DELETE FROM sessions WHERE expires_at < NOW()")) {
            int deleted = ps.executeUpdate();
            if (deleted > 0) log.info("Cleaned up {} expired sessions", deleted);
        } catch (Exception e) {
            log.warn("Failed to cleanup expired sessions: {}", e.getMessage());
        }
    }

    public static class ApiConfig {
        public String[] keys = {};
        /** Ключ серверов: конец матча на 90+ игроков — ~5 запросов на игрока плюс heartbeat (было 500 — хвост без наград). */
        public int rateLimitPerMinute = 3000;
        public int rateLimitPerMinuteAdmin = 10;
        public String adminTelegramIds = "";
        public String[] rateLimitBypassKeys = {};
    }

    public static class LoggingConfig {
        public String level = "INFO";
        public String file = "logs/core-service.log";
    }

    private static boolean ipv6LoopbackUsable() {
        try (var s = new java.net.ServerSocket(0, 1, java.net.InetAddress.getByName("::1"))) {
            return true;
        } catch (java.io.IOException e) {
            log.info("IPv6 loopback недоступен — слушаем только 127.0.0.1: {}", e.getMessage());
            return false;
        }
    }
}
