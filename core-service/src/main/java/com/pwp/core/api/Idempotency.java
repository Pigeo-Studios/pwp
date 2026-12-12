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
 * <p>Хранится только успешный ответ (200 и {@code "success":true}): после внутренней ошибки повтор выполнится заново.
 * Ключ — в области пути (один ключ на разные пути не столкнётся). Тест — {@code IdempotencyTest}.
 */
public final class Idempotency {
    private Idempotency() {}

    private static final Logger LOG = LoggerFactory.getLogger(Idempotency.class);

    public static final String HEADER = "Idempotency-Key";

    /** Сколько помним ключ: повторы идут секундами, запас — на ручной перезапуск. */
    public static final long KEEP_MS = 7L * 24 * 3600 * 1000;

    /** Пути, где повтор начислил бы второй раз. */
    public static final Set<String> PATHS = Set.of(
            "/api/v1/match/save",
            "/api/v1/xp/add",
            "/api/v1/currency/add",
            "/api/v1/player/save",
            // выдача персонала (повтор той же формы не начисляет второй раз)
            "/api/v1/admin/grant");

    private static final Pattern KEY = Pattern.compile("[A-Za-z0-9._:-]{8,120}");
    private static final String REPLAYED = "idemReplayed";

    public record Saved(int status, String body) {}

    public interface Store {
        Saved find(String key) throws Exception;

        void save(String key, int status, String body, long now) throws Exception;
    }

    /** Ключ хранилища или null — запрос не участвует (не тот метод/путь, нет или мусорный заголовок). */
    public static String scopedKey(String method, String path, String header) {
        if (!"POST".equalsIgnoreCase(method) || header == null) return null;
        String p = path.endsWith("/") ? path.substring(0, path.length() - 1) : path;
        if (!PATHS.contains(p) || !KEY.matcher(header).matches()) return null;
        return p + "|" + header;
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
            Saved s;
            try {
                s = store.find(key);
            } catch (Exception e) {
                LOG.warn("Idempotency: не прочитан ключ — запрос выполнится", e);
                return;
            }
            if (s == null) return;
            ctx.attribute(REPLAYED, true);
            ctx.status(s.status()).contentType("application/json").result(s.body());
            ctx.skipRemainingHandlers();
        });
        app.after("/api/*", ctx -> {
            String key = key(ctx);
            if (key == null || Boolean.TRUE.equals(ctx.attribute(REPLAYED))) return;
            String body = ctx.result();
            if (!storable(ctx.statusCode(), body)) return;
            try {
                store.save(key, ctx.statusCode(), body, System.currentTimeMillis());
            } catch (Exception e) {
                LOG.warn("Idempotency: ответ не сохранён — повтор выполнится заново", e);
            }
        });
    }

    private static String key(Context ctx) {
        if (ctx.method() != HandlerType.POST) return null;
        return scopedKey("POST", ctx.path(), ctx.header(HEADER));
    }
}
