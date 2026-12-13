package com.pwp.core.api;

import com.pwp.core.auth.AuthMiddleware;
import com.pwp.core.db.ClanRepository;
import com.pwp.core.model.ApiResponse;
import io.javalin.Javalin;
import io.javalin.http.Context;
import io.javalin.http.UnauthorizedResponse;
import java.util.Map;

/**
 * «Сообщество» лаунчера (волна 3Б, K) — лёгкое: профиль, друзья, пати, переписки, приглашения в клан. Всё под
 * {@code /api/v1/launcher/social/...}, uuid — только из сессии лаунчера (подпись запроса, как у прочих). Обработчики
 * — те же, что у кабинета сайта: {@code MeController.friendRoutes}, {@code PartyController.personal},
 * {@code OffGameChatController} (источник {@code launcher}); тяжёлое (управление кланом, турниры) — на сайте через
 * {@code web-code}. История ЛС — {@code GET .../dm?with=<uuid>}: uuid собеседника в пути {@code AccessPolicy} для
 * сессии считает чужим.
 */
public final class LauncherSocial {
    static final String PREFIX = "/api/v1/launcher/social";

    private LauncherSocial() {}

    static String uuid(Context ctx) {
        String u = ctx.attribute(AuthMiddleware.SESSION_UUID);
        if (u == null || u.isBlank()) throw new UnauthorizedResponse("session required");
        return CommunityController.uuid(u);
    }

    public static void register(Javalin app) {
        MeController.friendRoutes(app, PREFIX, LauncherSocial::uuid);
        OffGameChatController.register(app, PREFIX, LauncherSocial::uuid, "launcher");
        // клан — коротко: свой клан и состав с «где», приглашения; ответить на приглашение (те же права, что в игре)
        app.get(PREFIX + "/clan", ctx -> {
            long now = System.currentTimeMillis();
            Map<String, Object> me = ClanRepository.me(uuid(ctx), now);
            ClanController.withPresence(me, now);
            ctx.json(ApiResponse.ok(me));
        });
        app.post(PREFIX + "/clan/answer", ctx -> {
            ClanController.Act a = ClanController.ACTS.get("answer");
            if (a == null) throw new io.javalin.http.NotFoundResponse();
            a.run(ctx, uuid(ctx), CommunityController.body(ctx.body()));
        });
    }
}
