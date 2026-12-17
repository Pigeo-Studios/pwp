package com.pwp.core.api;

import io.javalin.Javalin;
import io.javalin.http.Context;
import io.javalin.http.HandlerType;
import java.util.Set;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Повтор без двойного начисления. Игровой сервер шлёт запись матча, XP, Coins и статистику с заголовком
 * {@code Idempotency-Key}; core запоминает успешный ответ, и повтор с тем же ключом (core не ответил вовремя, сеть
 * мигнула) получает сохранённый ответ, не выполняя запрос второй раз. Без заголовка всё как раньше.
 *
 * <p>Ключ резервируется ДО выполнения (INSERT в таблицу с PRIMARY KEY, строка «в работе» — {@code status = 0}):
 * параллельный запрос с тем же ключом не выполняется, а ждёт до {@link #WAIT_MS} готовый ответ; не дождался — 503
 * с {@code Retry-After} («в работе, повтори»): мод повторяет 503 в пределах своего бюджета, а 409 счёл бы отказом и
 * бросил запись матча/награду.
 * Хранится только успешный ответ (200 и {@code "success":true}); после ошибки резерв снимается, и повтор выполнится
 * заново. Резерв, брошенный упавшим запросом, через {@link #STALE_MS} забирает следующий повтор.
 *
 * <p>Область ключа — путь, кто спрашивает (админ, сессия или хэш заголовка {@code Authorization}), uuid игрока из
 * тела и сам заголовок; в базе — SHA-256 от неё (64 символа). Тест — {@code IdempotencyTest}.
 */
public final class Idempotency {
    private Idempotency() {}

    private static final Logger LOG = LoggerFactory.getLogger(Idempotency.class);

    public static final String HEADER = "Idempotency-Key";

    /** Сколько помним ключ: повторы идут секундами, запас — на ручной перезапуск. */
    public static final long KEEP_MS = 7L * 24 * 3600 * 1000;

    /** Сколько повтор ждёт, пока первый запрос с тем же ключом закончит (тайм-аут мода — 5 с). */
    static long WAIT_MS = 4_000;

    /** Резерв старше этого — брошен (процесс упал посреди запроса): его забирает следующий повтор. */
    static long STALE_MS = 120_000;

    private static final long POLL_MS = 50;

    /** {@code status} строки «в работе»: ответа ещё нет. */
    public static final int PENDING = 0;

    /** Пути, где повтор начислил бы второй раз. */
    public static final Set<String> PATHS = Set.of(
            "/api/v1/match/save",
            "/api/v1/xp/add",
            "/api/v1/currency/add",
            "/api/v1/player/save",
            // выдача персонала (повтор той же формы не начисляет второй раз)
            "/api/v1/admin/grant");

    /** Поля тела с игроком, которому начисляют: один ключ для разных игроков не столкнётся. */
    private static final String[] TARGET_FIELDS = {"uuid", "playerUuid", "player_uuid", "targetUuid", "target_uuid", "target"};

    private static final Pattern KEY = Pattern.compile("[A-Za-z0-9._:-]{8,120}");
    private static final String REPLAYED = "idemReplayed";
    private static final String RESERVED = "idemReserved";

    public record Saved(int status, String body) {}

    /** Хранилище ключей. Ключ — {@link #storageKey}; {@code status} {@link #PENDING} — запрос ещё выполняется. */
    public interface Store {
        Saved find(String key) throws Exception;

        /** Атомарно занять ключ (строка «в работе»); false — ключ уже есть. */
        boolean reserve(String key, long now) throws Exception;

        /** Забрать брошенный резерв (в работе и старше {@code staleBefore}); false — не брошен или уже готов. */
        boolean takeOver(String key, long now, long staleBefore) throws Exception;

        /** Записать готовый ответ в занятый ключ. */
        void save(String key, int status, String body, long now) throws Exception;

        /** Снять свой резерв после ошибки: повтор выполнится заново. Готовый ответ не трогает. */
        void release(String key) throws Exception;
    }

    /** Через сколько секунд повторить запрос, ответ на который ещё «в работе» (заголовок {@code Retry-After}). */
    static final int RETRY_AFTER_S = 2;

    /** Участвует ли запрос (метод, путь, заголовок) — дёшево, без чтения тела. */
    public static boolean participates(String method, String path, String header) {
        if (!"POST".equalsIgnoreCase(method) || header == null || path == null) return false;
        return PATHS.contains(normPath(path)) && KEY.matcher(header).matches();
    }

    private static String normPath(String path) {
        return path.endsWith("/") ? path.substring(0, path.length() - 1) : path;
    }

    /** Область ключа или null — запрос не участвует (не тот метод/путь, нет или мусорный заголовок). */
    public static String scopedKey(String method, String path, String header, String subject) {
        if (!participates(method, path, header)) return null;
        return normPath(path) + "|" + (subject == null ? "-" : subject) + "|" + header;
    }

    /** Ключ в базе: SHA-256 области (колонка VARCHAR(200), а область с uuid и ключом бывает длиннее). */
    public static String storageKey(String scoped) {
        return sha256(scoped);
    }

    /** Сохранять ли ответ: только успех — после ошибки повтор должен выполниться. */
    public static boolean storable(int status, String body) {
        return status == 200 && body != null && body.replace(" ", "").contains("\"success\":true");
    }

    /** Ставит до/после-обработчики. Вызывать после авторизации: повтор отдаётся только прошедшему проверку. */
    public static void install(Javalin app, Store store) {
        app.before("/api/*", ctx -> {
            String key = key(ctx);
            if (key == null) return;
            try {
                if (store.reserve(key, System.currentTimeMillis())) {
                    ctx.attribute(RESERVED, key);
                    return;
                }
                long deadline = System.currentTimeMillis() + WAIT_MS;
                while (true) {
                    long now = System.currentTimeMillis();
                    Saved s = store.find(key);
                    if (s != null && s.status() != PENDING) {
                        ctx.attribute(REPLAYED, true);
                        ctx.status(s.status()).contentType("application/json").result(s.body());
                        ctx.skipRemainingHandlers();
                        return;
                    }
                    // первый запрос не удался и снял резерв — или резерв брошен: выполняем сами
                    if ((s == null && store.reserve(key, now)) || (s != null && store.takeOver(key, now, now - STALE_MS))) {
                        ctx.attribute(RESERVED, key);
                        return;
                    }
                    if (now >= deadline) break;
                    Thread.sleep(POLL_MS);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (Exception e) {
                // хранилище недоступно: как до резерва — запрос выполнится (начисление само упадёт без базы)
                LOG.warn("Idempotency: ключ не прочитан — запрос выполнится", e);
                return;
            }
            // первый ещё выполняется: 503 + Retry-After — «повтори позже», а не деловой отказ (409 мод не повторяет)
            ctx.attribute(REPLAYED, true);
            ctx.header("Retry-After", String.valueOf(RETRY_AFTER_S));
            ctx.status(503).json(com.pwp.core.model.ApiResponse.error("request with this Idempotency-Key in progress"));
            ctx.skipRemainingHandlers();
        });
        app.after("/api/*", ctx -> {
            String key = ctx.attribute(RESERVED);
            if (key == null || Boolean.TRUE.equals(ctx.attribute(REPLAYED))) return;
            String body = ctx.result();
            try {
                if (storable(ctx.statusCode(), body)) {
                    store.save(key, ctx.statusCode(), body, System.currentTimeMillis());
                } else {
                    store.release(key);
                }
            } catch (Exception e) {
                LOG.warn("Idempotency: ответ не сохранён — повтор выполнится после срока резерва", e);
            }
        });
    }

    private static String key(Context ctx) {
        if (ctx.method() != HandlerType.POST) return null;
        String header = ctx.header(HEADER);
        // сначала метод/путь/заголовок: тело (до 64 МБ у кадров античита) читаем и разбираем только у участников
        if (!participates("POST", ctx.path(), header)) return null;
        String scoped = scopedKey("POST", ctx.path(), header, subject(ctx));
        return scoped == null ? null : storageKey(scoped);
    }

    /** Кто спрашивает и кому начисляют: админ/сессия/ключ API (хэш, сам ключ не хранится) + игрок из тела. */
    static String subject(Context ctx) {
        String who;
        Object admin = ctx.attribute("adminUuid");
        Object session = ctx.attribute(com.pwp.core.auth.AuthMiddleware.SESSION_UUID);
        String auth = ctx.header("Authorization");
        if (admin != null) who = "a:" + admin;
        else if (session != null) who = "s:" + session;
        else if (auth != null) who = "k:" + sha256(auth).substring(0, 16);
        else who = "-";
        return who + ":" + target(ctx.body());
    }

    /** uuid/ник игрока из тела (первое из {@link #TARGET_FIELDS}); "" — нет или тело не JSON. */
    static String target(String body) {
        if (body == null || body.isBlank() || !body.trim().startsWith("{")) return "";
        try {
            com.google.gson.JsonObject json = com.google.gson.JsonParser.parseString(body).getAsJsonObject();
            for (String f : TARGET_FIELDS) {
                com.google.gson.JsonElement v = json.get(f);
                if (v != null && v.isJsonPrimitive()) return v.getAsString().trim().toLowerCase(java.util.Locale.ROOT);
            }
        } catch (RuntimeException e) {
            LOG.debug("Idempotency: тело не JSON: {}", e.getMessage());
        }
        return "";
    }

    private static String sha256(String s) {
        try {
            byte[] d = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(s.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(64);
            for (byte b : d) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 недоступен", e);
        }
    }
}
