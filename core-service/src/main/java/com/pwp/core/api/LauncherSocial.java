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
 * сессии считает чужим. Справочник гербов — {@code GET .../clan/look} (атлас — публичный {@code /clan-emblems.png}).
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
        PrivacyController.personal(app, PREFIX, LauncherSocial::uuid); // приватность — как на сайте и в игре
        // клан — коротко: свой клан и состав с «где», приглашения
        app.get(PREFIX + "/clan", ctx -> {
            long now = System.currentTimeMillis();
            Map<String, Object> me = ClanRepository.me(uuid(ctx), now);
            ClanController.withPresence(me, uuid(ctx), now);
            ctx.json(ApiResponse.ok(me));
        });
        // справочник гербов (формы, символы в порядке атласа, фоны, цвета) — лаунчер рисует герб клана по атласу
        // /clan-emblems.png тем же правилом, что игра и сайт; данных игроков тут нет
        app.get(PREFIX + "/clan/look", ctx -> {
            uuid(ctx);
            int level = Params.intParam(ctx, "level", 1, 1, com.pwp.api.social.ClanLevels.MAX_LEVEL);
            ctx.json(ApiResponse.ok(ClanController.lookCatalog(level, com.pwp.core.db.SocialConfigStore.get())));
        });
        // ответить на приглашение и позвать в клан (13.12: из карточки друга) — те же дела и права, что в игре и на сайте
        for (String name : java.util.List.of("answer", "invite")) {
            app.post(PREFIX + "/clan/" + name, ctx -> {
                ClanController.Act a = ClanController.ACTS.get(name);
                if (a == null) throw new io.javalin.http.NotFoundResponse();
                a.run(ctx, uuid(ctx), CommunityController.body(ctx.body()));
            });
        }
    }
}
