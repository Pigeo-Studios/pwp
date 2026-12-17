package com.pwp.core.auth;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.pwp.core.CoreApplication;
import com.pwp.core.db.PlayerRepository;
import io.javalin.http.Context;
import io.javalin.http.TooManyRequestsResponse;
import io.javalin.http.UnauthorizedResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class AuthMiddleware {

    private static final Logger log = LoggerFactory.getLogger(AuthMiddleware.class);
    private static final Map<String, RateBucket> rateBuckets = new ConcurrentHashMap<>();
    private static long lastCleanup = System.currentTimeMillis();

    /** Лимит публичного API на IP в минуту (сайт делает 3–4 запроса на страницу). */
    static final int PUBLIC_PER_MINUTE = 120;

    /** Лимит открытых путей аккаунта ({@code /api/v1/account/*}) на IP в минуту. */
    static final int ACCOUNT_PER_MINUTE = 30;

    /** authlib с одного адреса в минуту (вход в игру — пара запросов; игровые серверы с этой машины — без лимита). */
    static final int AUTHLIB_PER_MINUTE = 120;

    /** Запросы агента античита по launch-токену с одного адреса в минуту (heartbeat — 2, детекты — единицы). */
    static final int LAUNCH_TOKEN_PER_MINUTE = 300;

    private static final String[] PUBLIC_PATHS = {
        "/api/v1/health",
        "/api/v1/auth/login",
        "/api/v1/auth/verify-2fa",
        "/api/v1/launcher/version",
        "/api/v1/launcher/manifest",
        "/api/v1/launcher/anticheat/artifact/",
        "/api/v1/launcher/p5/",
        "/api/v1/admin/",
        "/api/v1/public/",
        "/authlib/",
        "/authlib/authserver/",
        "/authlib/sessionserver/",
        "/launcher/files/"
    };

    /** Потолок тела запросов входа и аккаунта: им хватает килобайт (общий — {@link #BODY_BYTES}). */
    public static final long SMALL_BODY_BYTES = 32 * 1024;
    private static final String[] SMALL_BODY_PATHS = {
        "/api/v1/auth/", "/api/v1/account/", "/api/v1/web/", "/api/v1/me", "/authlib/"
    };

    /** Общий потолок тела остальных путей {@code /api/*}: JSON запросов — килобайты, киты фракции — ~80 КБ. */
    public static final long BODY_BYTES = 256 * 1024;

    /** Запись матча: ~1 КБ на игрока, за матч заходит и больше сотни — запас вчетверо от общего потолка. */
    public static final long MATCH_BODY_BYTES = 1024 * 1024;

    /** Единственный большой путь — кадр экрана античита (base64 BMP); его потолок — {@code maxRequestSize} core. */
    static final String BIG_BODY_PATH = "/api/v1/launcher/anticheat/screenshot";

    /** Агент античита (клиент из другого репо): тело без длины (chunked) не отклоняется, потолок длины — тот же. */
    private static final String AGENT_PATH = "/api/v1/launcher/anticheat/";

    /**
     * Потолок тела до его чтения: вход, аккаунт, сайт и authlib — {@link #SMALL_BODY_BYTES} (проверка безопасности
     * 13.12, п. 2), запись матча — {@link #MATCH_BODY_BYTES}, остальное — {@link #BODY_BYTES}; кадр античита — без
     * своего потолка. Длиннее или без длины (chunked) — 413.
     */
    public static void limitBody(Context ctx) {
        String path = ctx.path();
        if (path.startsWith(BIG_BODY_PATH)) return;
        long limit = BODY_BYTES;
        boolean small = false;
        for (String p : SMALL_BODY_PATHS) {
            if (path.startsWith(p)) {
                limit = SMALL_BODY_BYTES;
                small = true;
                break;
            }
        }
        if (!small && path.startsWith("/api/v1/match/save")) limit = MATCH_BODY_BYTES;
        long len = ctx.contentLength();
        boolean chunked = len < 0 && ctx.header("Transfer-Encoding") != null;
        if (len > limit || (chunked && (small || !path.startsWith(AGENT_PATH)))) {
            throw new io.javalin.http.ContentTooLargeResponse("request body too large");
        }
    }

    /**
     * {@code /authlib/*} идёт мимо {@link #handle} (он висит на {@code /api/*}): маленькое тело и лимит по адресу.
     * Каждый join/validate — запросы в БД с пулом в 10 соединений, без лимита поток пустышек закрывал вход в игру.
     * Игровые серверы спрашивают hasJoined/profile с этой же машины напрямую — их не считаем.
     */
    public static void authlib(Context ctx) {
        limitBody(ctx);
        if (ClientIp.isLocalDirect(ctx)) return;
        if (!checkIpRateLimit("authlib:" + ClientIp.group(ctx), AUTHLIB_PER_MINUTE)) {
            throw new TooManyRequestsResponse("Rate limit exceeded");
        }
    }

    public static void handle(Context ctx, CoreApplication.ApiConfig apiConfig) {
        String path = ctx.path();
        limitBody(ctx);

        // Сайт (волна 2): /api/v1/me/* — только веб-сессия по cookie (uuid из сессии), ни ключ, ни токен лаунчера;
        // вход сайта — без ключа, со своим лимитом по IP и защитой записи (WebAuth)
        if (WebAuth.isMe(path)) {
            WebAuth.handle(ctx);
            return;
        }
        if (path.startsWith("/api/v1/web/")) {
            WebAuth.handlePublic(ctx, true);
            return;
        }
        // Открытая регистрация и восстановление (волна 2): без ключа, со своим лимитом по IP
        if (path.startsWith("/api/v1/account/")) {
            if (!checkIpRateLimit("account:" + ClientIp.group(ctx), ACCOUNT_PER_MINUTE)) {
                throw new TooManyRequestsResponse("Rate limit exceeded");
            }
            return;
        }

        // Публичное API сайта (этап 10d/13): без ключа, но со своим лимитом по IP — раньше публичные пути
        // возвращались до любой проверки и не ограничивались вовсе
        if (path.startsWith("/api/v1/public/")) {
            if (!checkIpRateLimit("public:" + ClientIp.group(ctx), PUBLIC_PER_MINUTE)) {
                throw new TooManyRequestsResponse("Rate limit exceeded");
            }
            return;
        }

        // Public endpoints — no auth required (rate limit only)
        // authlib ограничивает свой before-обработчик (authlib), он не под /api/*. Логи лаунчер в core не шлёт:
        // игрок копирует их и сам присылает в Discord/Telegram
        for (String p : PUBLIC_PATHS) {
            if (path.startsWith(p)) return;
        }

        // ── Агент античита: аутентификация по launch-токену (X-Launch-Token) ──
        // Агент ходит на сервер напрямую (архитектура PJM) и не может подписать
        // X-PWP-Sign. Валидность токена проверяется по anticheat_sessions. Если токен
        // не предъявлен — падаем в обычную проверку (API key / HMAC лаунчера).
        // Heartbeat может «воскресить» истёкшую сессию (провал сети > 30 мин) — для
        // него достаточно факта существования токена; expiry продлит сам хэндлер.
        if (path.startsWith("/api/v1/launcher/anticheat/")
                && !path.startsWith("/api/v1/launcher/anticheat/artifact/")) {
            String launchToken = ctx.header("X-Launch-Token");
            // до запроса в БД: launch-токен есть у любого игрока, а без лимита агент слал detect/files без предела
            // (проверка безопасности 13.12, docs/SECURITY_REVIEW.md)
            if (launchToken != null
                    && !checkIpRateLimit("launch:" + ClientIp.group(ctx), LAUNCH_TOKEN_PER_MINUTE)) {
                throw new TooManyRequestsResponse("Rate limit exceeded");
            }
            if (launchToken != null && validLaunchToken(launchToken)) {
                ctx.attribute(AUTH_KIND, "launchToken");
                return;
            }
            if (launchToken != null && path.endsWith("/heartbeat") && launchTokenExists(launchToken)) {
                ctx.attribute(AUTH_KIND, "launchToken");
                return;
            }
        }

        // ── API key auth (server-to-server) ──
        String authHeader = ctx.header("Authorization");
        if (authHeader != null && authHeader.startsWith("Bearer ")) {
            String token = authHeader.substring("Bearer ".length());
            if (isApiKey(token, apiConfig.keys)) {
                if (!isBypassKey(token, apiConfig) && !checkRateLimit(token, apiConfig)) {
                    log.warn("Rate limit exceeded for key");
                    throw new TooManyRequestsResponse("Rate limit exceeded");
                }
                ctx.attribute(AUTH_KIND, "apiKey");
                return;
            }
        }

        // IP-based rate limiting (сессии лаунчера; IP — настоящий, из X-Forwarded-For от Caddy)
        String ip = ClientIp.of(ctx);
        if (!checkIpRateLimit(ClientIp.group(ctx), 300)) {
            log.warn("IP rate limit exceeded: {}", ip);
            throw new TooManyRequestsResponse("Rate limit exceeded");
        }

        // ── Launcher session HMAC ──
        String signHeader = ctx.header("X-PWP-Sign");
        if (signHeader == null || !signHeader.contains(":")) {
            throw new UnauthorizedResponse("Access denied: launcher required");
        }

        String[] parts = signHeader.split(":", 2);
        if (parts.length != 2) {
            throw new UnauthorizedResponse("Access denied: invalid signature");
        }

        String timestamp = parts[0];
        String signature = parts[1];

        try {
            long ts = Long.parseLong(timestamp);
            long now = System.currentTimeMillis();
            if (Math.abs(now - ts) > 30_000) {
                throw new UnauthorizedResponse("Access denied: expired request");
            }
        } catch (NumberFormatException e) {
            throw new UnauthorizedResponse("Access denied: invalid timestamp");
        }

        String signData = timestamp + ":" + path;
        String sessionSecret = findSessionSecret(ctx);

        if (sessionSecret == null) {
            log.warn("No session secret for {} from {} (path={})", ctx.method(), ip, path);
            throw new UnauthorizedResponse("Access denied: no valid session");
        }

        if (!hmacVerify(signData, signature, sessionSecret)) {
            log.warn("Invalid signature for {} from {} (path={})", ctx.method(), ip, path);
            throw new UnauthorizedResponse("Access denied: invalid signature");
        }

        // Сессия игрока: серверные эндпоинты запрещены, менять можно только своё (AccessPolicy)
        String sessionUuid = findSessionUuid(ctx);
        ctx.attribute(AUTH_KIND, "session");
        if (sessionUuid != null) ctx.attribute(SESSION_UUID, sessionUuid);
        String deny = AccessPolicy.denyReason(ctx.method().name(), path, ctx.body(), sessionUuid);
        if (deny != null) {
            log.warn("Session denied ({}) for {} {} from {}", deny, ctx.method(), path, ip);
            throw new io.javalin.http.ForbiddenResponse("Access denied: " + deny);
        }
    }

    /** Атрибуты контекста для хэндлеров: способ аутентификации и uuid владельца сессии. */
    public static final String AUTH_KIND = "authKind";

    public static final String SESSION_UUID = "sessionUuid";

    /** uuid игрока по access-токену запроса (тот же, по которому найден hmac-секрет). */
    private static String findSessionUuid(Context ctx) {
        try {
            // Лаунчер v5+ шлёт токен заголовком (адрес с query оседает в логах прокси)
            String token = headerToken(ctx);
            String body = ctx.body();
            if (token == null && body != null && !body.isBlank() && body.trim().startsWith("{")) {
                JsonObject json = GSON.fromJson(body, JsonObject.class);
                if (json.has("accessToken")) token = json.get("accessToken").getAsString();
                else if (json.has("access_token")) token = json.get("access_token").getAsString();
            }
            // из адресной строки токен не принимается: адрес оседает в логах прокси и истории (лаунчер шлёт заголовок)
            return token == null ? null : PlayerRepository.findSessionPlayer(token);
        } catch (Exception e) {
            log.debug("Failed to find session uuid: {}", e.getMessage());
            return null;
        }
    }

    /** true, если launch-токен существует и не истёк (аутентификация агента). */
    private static boolean validLaunchToken(String launchToken) {
        if (launchToken == null || launchToken.isEmpty()) return false;
        try (var c = com.pwp.core.db.DatabaseManager.getConnection();
             var ps = c.prepareStatement(
                 "SELECT 1 FROM anticheat_sessions WHERE launch_token = ? AND expires_at > CURRENT_TIMESTAMP LIMIT 1")) {
            ps.setString(1, launchToken);
            try (var rs = ps.executeQuery()) {
                return rs.next();
            }
        } catch (Exception e) {
            log.warn("launch token check failed: {}", e.getMessage());
            return false;
        }
    }

    /** true, если launch-токен существует (без проверки срока — для heartbeat). */
    private static boolean launchTokenExists(String launchToken) {
        if (launchToken == null || launchToken.isEmpty()) return false;
        try (var c = com.pwp.core.db.DatabaseManager.getConnection();
             var ps = c.prepareStatement(
                 "SELECT 1 FROM anticheat_sessions WHERE launch_token = ? LIMIT 1")) {
            ps.setString(1, launchToken);
            try (var rs = ps.executeQuery()) {
                return rs.next();
            }
        } catch (Exception e) {
            return false;
        }
    }

    private static String hmacSha256(String data, String secret) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            SecretKeySpec key = new SecretKeySpec(secret.getBytes("UTF-8"), "HmacSHA256");
            mac.init(key);
            return bytesToHex(mac.doFinal(data.getBytes("UTF-8")));
        } catch (Exception e) {
            return "";
        }
    }

    private static String bytesToHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder();
        for (byte b : bytes) sb.append(String.format("%02x", b));
        return sb.toString();
    }

    private static boolean isBypassKey(String token, CoreApplication.ApiConfig apiConfig) {
        return isApiKey(token, apiConfig.rateLimitBypassKeys);
    }

    /**
     * Токен равен одному из ключей. Сравнение за постоянное время и без раннего выхода по списку: по времени
     * ответа ключ не подобрать.
     */
    public static boolean isApiKey(String token, String[] keys) {
        if (token == null || keys == null) return false;
        byte[] t = token.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        boolean found = false;
        for (String k : keys) {
            if (k == null || k.isEmpty()) continue;
            found |= java.security.MessageDigest.isEqual(t, k.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
        return found;
    }

    /**
     * Неудачные входы в {@code /api/v1/admin/*} с одного IP за минуту, после которых IP получает 429. Админ-пути
     * проходят мимо общего лимита (их проверяет {@code AdminController.verifyAdmin}) — без этого ключ подбирался
     * без ограничений. Считаются только отказы: пульт и веб-модерация с верным ключом лимит не тратят.
     */
    public static final int ADMIN_FAILS_PER_MINUTE = 20;

    private static final Map<String, RateBucket> adminFailBuckets = new ConcurrentHashMap<>();

    public static boolean adminBlocked(String ip) {
        RateBucket b = adminFailBuckets.get(ip);
        if (b == null) return false;
        synchronized (b) {
            return System.currentTimeMillis() - b.windowStart <= 60_000 && b.count >= ADMIN_FAILS_PER_MINUTE;
        }
    }

    public static void adminFailed(String ip) {
        long now = System.currentTimeMillis();
        if (adminFailBuckets.size() > 10_000) adminFailBuckets.entrySet().removeIf(e -> now - e.getValue().windowStart > 120_000);
        RateBucket b = adminFailBuckets.computeIfAbsent(ip, k -> new RateBucket(now));
        synchronized (b) {
            if (now - b.windowStart > 60_000) { b.windowStart = now; b.count = 0; }
            b.count++;
        }
    }

    private static boolean checkRateLimit(String key, CoreApplication.ApiConfig apiConfig) {
        int limit = apiConfig.rateLimitPerMinute;
        long now = System.currentTimeMillis();
        if (now - lastCleanup > 300_000) {
            lastCleanup = now;
            rateBuckets.entrySet().removeIf(e -> now - e.getValue().windowStart > 120_000);
        }
        RateBucket bucket = rateBuckets.computeIfAbsent(key, k -> new RateBucket(now));
        synchronized (bucket) {
            if (now - bucket.windowStart > 60_000) { bucket.windowStart = now; bucket.count = 0; }
            bucket.count++;
            return bucket.count <= limit;
        }
    }

    private static final Map<String, RateBucket> ipBuckets = new ConcurrentHashMap<>();

    private static volatile long lastIpCleanup = 0;

    public static boolean checkIpRateLimit(String ip, int maxPerMinute) {
        long now = System.currentTimeMillis();
        if (now - lastIpCleanup > 300_000) { // без чистки карта росла бесконечно
            lastIpCleanup = now;
            ipBuckets.entrySet().removeIf(e -> now - e.getValue().windowStart > 120_000);
        }
        RateBucket bucket = ipBuckets.computeIfAbsent(ip, k -> new RateBucket(now));
        synchronized (bucket) {
            if (now - bucket.windowStart > 60_000) { bucket.windowStart = now; bucket.count = 0; }
            bucket.count++;
            return bucket.count <= maxPerMinute;
        }
    }

    private static boolean hmacVerify(String data, String signature, String secret) {
        String expected = hmacSha256(data, secret);
        return constantTimeEquals(expected, signature);
    }

    private static boolean constantTimeEquals(String a, String b) {
        if (a.length() != b.length()) return false;
        int result = 0;
        for (int i = 0; i < a.length(); i++) {
            result |= a.charAt(i) ^ b.charAt(i);
        }
        return result == 0;
    }

    private static final Gson GSON = new Gson();

    /** Access-токен лаунчера из заголовка {@code X-PWP-Access} (null — нет или мусор). */
    /**
     * Токен сессии лаунчера этого запроса: заголовок {@code X-PWP-Access} или поле {@code accessToken}/{@code
     * access_token} тела; null — нет (запрос по ключу).
     */
    public static String sessionToken(Context ctx) {
        String token = headerToken(ctx);
        if (token != null) return token;
        try {
            String body = ctx.body();
            if (body == null || body.isBlank() || !body.trim().startsWith("{")) return null;
            JsonObject json = GSON.fromJson(body, JsonObject.class);
            if (json.has("accessToken") && json.get("accessToken").isJsonPrimitive()) return json.get("accessToken").getAsString();
            if (json.has("access_token") && json.get("access_token").isJsonPrimitive()) return json.get("access_token").getAsString();
        } catch (RuntimeException e) {
            log.debug("sessionToken: тело не JSON: {}", e.getMessage());
        }
        return null;
    }

    static String headerToken(Context ctx) {
        String h = ctx.header("X-PWP-Access");
        if (h == null) return null;
        h = h.trim();
        return h.isEmpty() || h.length() > 256 ? null : h;
    }

    /**
     * HMAC-секрет сессии лаунчера по её access-токену (шов для теста без базы). Ищется только в {@code sessions}: игровой
     * токен ({@link GameTokens}, {@code auth_tokens}) здесь не находится — маршрутов лаунчера и аккаунта он не открывает.
     */
    interface SecretLookup {
        String secret(String accessToken) throws Exception;
    }

    static volatile SecretLookup secretByAccess = PlayerRepository::findHmacSecretByAccessToken;

    private static String findSessionSecret(Context ctx) {
        try {
            String fromHeader = headerToken(ctx);
            if (fromHeader != null) return secretByAccess.secret(fromHeader);
            // токен в теле — только у маленьких запросов: иначе аноним с любым X-PWP-Sign заставлял core читать и
            // разбирать до 64 МБ (общий предел ради кадров античита) до всякой проверки
            long len = ctx.contentLength();
            if (len < 0 || len > SMALL_BODY_BYTES) return null;
            String body = ctx.body();
            if (body != null && !body.isBlank()) {
                JsonObject json = GSON.fromJson(body, JsonObject.class);
                if (json.has("accessToken")) {
                    return secretByAccess.secret(json.get("accessToken").getAsString());
                }
                if (json.has("access_token")) {
                    return secretByAccess.secret(json.get("access_token").getAsString());
                }
                if (json.has("refreshToken")) {
                    return PlayerRepository.findHmacSecretByRefreshToken(json.get("refreshToken").getAsString());
                }
                if (json.has("refresh_token")) {
                    return PlayerRepository.findHmacSecretByRefreshToken(json.get("refresh_token").getAsString());
                }
            }
        } catch (Exception e) {
            log.debug("Failed to find session secret: {}", e.getMessage());
        }
        return null;
    }

    private static class RateBucket {
        long windowStart; int count;
        RateBucket(long now) { this.windowStart = now; }
    }
}
