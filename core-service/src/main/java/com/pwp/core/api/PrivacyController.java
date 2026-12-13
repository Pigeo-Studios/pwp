package com.pwp.core.api;

import static com.pwp.core.api.AccountController.str;

import com.google.gson.JsonObject;
import com.pwp.api.social.Privacy;
import com.pwp.core.db.PrivacyRepository;
import com.pwp.core.model.ApiResponse;
import io.javalin.Javalin;
import io.javalin.http.Context;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Настройки приватности игрока (pwp-logic {@link Privacy}) — одни маршруты для всех мест, где их меняют:
 * <ul>
 *   <li>сайт — {@code GET/POST /api/v1/me/privacy} (uuid из веб-сессии);
 *   <li>лаунчер — {@code GET/POST /api/v1/launcher/social/privacy} (uuid из сессии лаунчера);
 *   <li>игра — {@code GET /api/v1/social/privacy/{uuid}}, {@code POST /api/v1/social/privacy} {uuid, key, value}
 *       (только игровые серверы по ключу: {@code /api/v1/social/*} в {@code AccessPolicy.SERVER_ONLY}).
 * </ul>
 * Ответ — {@code {settings: {поле: ответ}, options: {поле: [ответы]}}}; запись — {@code {key, value}} одно поле.
 * Проверяют настройки только core ({@link PrivacyRepository}).
 */
public final class PrivacyController {
    private PrivacyController() {}

    /** Маршруты владельца: uuid — только из сессии ({@code uuidOf}). */
    static void personal(Javalin app, String prefix, Function<Context, String> uuidOf) {
        app.get(prefix + "/privacy", ctx -> ctx.json(ApiResponse.ok(view(uuidOf.apply(ctx)))));
        app.post(prefix + "/privacy", ctx -> {
            String uuid = uuidOf.apply(ctx);
            set(ctx, uuid, CommunityController.body(ctx.body()));
        });
    }

    /** Маршруты игрового сервера (по ключу): uuid — из пути/тела, сервер сам взял его у игрока. */
    static void server(Javalin app) {
        app.get("/api/v1/social/privacy/{uuid}", ctx ->
                ctx.json(ApiResponse.ok(view(CommunityController.uuid(ctx.pathParam("uuid"))))));
        app.post("/api/v1/social/privacy", ctx -> {
            JsonObject o = CommunityController.body(ctx.body());
            set(ctx, CommunityController.uuid(str(o, "uuid")), o);
        });
    }

    private static void set(Context ctx, String uuid, JsonObject o) throws Exception {
        String deny = PrivacyRepository.set(uuid, str(o, "key"), str(o, "value"), System.currentTimeMillis());
        ctx.json(deny != null ? ApiResponse.error(deny) : ApiResponse.ok(view(uuid)));
    }

    /** Текущие настройки и допустимые ответы по полям (клиенты рисуют переключатели по {@code options}). */
    static Map<String, Object> view(String uuid) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("settings", PrivacyRepository.get(uuid).toMap());
        Map<String, List<String>> options = new LinkedHashMap<>();
        for (Privacy.Field f : Privacy.Field.values()) {
            List<String> l = new ArrayList<>();
            for (Privacy.Audience a : f.options) l.add(a.name());
            options.put(f.key, l);
        }
        m.put("options", options);
        return m;
    }
}
