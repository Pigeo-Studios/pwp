package com.pwp.core.api;

import com.google.gson.JsonObject;
import com.pwp.core.db.ClanRepository;
import com.pwp.core.db.FriendRepository;
import com.pwp.core.db.PlayerRepository;
import com.pwp.core.events.EventHub;
import com.pwp.core.model.ApiResponse;
import com.pwp.core.model.Player;
import com.pwp.core.social.OffGameChat;
import io.javalin.Javalin;
import io.javalin.http.Context;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Переписки вне игры (волна 3Б, шаг I): ЛС друзей и чат клана — история и отправка из кабинета сайта
 * ({@code /api/v1/me/...}, источник {@code site}) и из лаунчера ({@code /api/v1/launcher/social/...}, {@code launcher}).
 * uuid — только из сессии. Текст проходит {@link OffGameChat} (очистка, мут из базы, частота, фильтр слов), затем те же
 * репозитории, что у игры ({@code FriendRepository.dm}: только друзьям, блок, ЛС выключены; {@code ClanRepository.chat}:
 * член клана, мут в клане, заморозка). Игра показывает строку тем же путём волны 3 с пометкой источника; лаунчеру и
 * сайту — событие {@code dm}/{@code clan} (только кто, полное — запросом).
 */
public final class OffGameChatController {
    /** Игрок по uuid сессии (шов для тестов). */
    interface Players {
        Player byUuid(String uuid) throws Exception;
    }

    static volatile Players players = PlayerRepository::findByUuid;

    private OffGameChatController() {}

    /**
     * Маршруты под {@code prefix}: {@code GET dm/{other}}, {@code POST dm}, {@code GET clan/chat}, {@code POST
     * clan/chat}.
     */
    public static void register(Javalin app, String prefix, Function<Context, String> uuidOf, String source) {
        app.get(prefix + "/dm/{other}", ctx -> history(ctx, uuidOf.apply(ctx), ctx.pathParam("other")));
        // то же с собеседником в query: сессии лаунчера AccessPolicy не даёт чужой uuid в пути
        app.get(prefix + "/dm", ctx -> history(ctx, uuidOf.apply(ctx), ctx.queryParam("with")));

        app.post(prefix + "/dm", ctx -> {
            Player me = me(ctx, uuidOf);
            if (me == null) return;
            JsonObject o = CommunityController.body(ctx.body());
            String to = SocialController.targetUuid(o, "to");
            if (to == null) {
                ctx.json(ApiResponse.error("not_found"));
                return;
            }
            long now = System.currentTimeMillis();
            OffGameChat.Check c = OffGameChat.check(me.uuid, str(o, "text"), now);
            if (!c.ok()) {
                ctx.json(ApiResponse.error(c.deny()));
                return;
            }
            FriendRepository.Sent s = FriendRepository.dm(me.uuid, me.nickname, to, c.text(), source, now);
            if (s.deny() != null) {
                ctx.json(ApiResponse.error(s.deny()));
                return;
            }
            EventHub.INSTANCE.publishTo(to, "dm", Map.of("kind", "dm", "from", me.nickname));
            ctx.json(ApiResponse.ok(Map.of("id", s.id(), "text", c.text())));
        });

        app.get(prefix + "/clan/chat", ctx -> {
            String me = uuidOf.apply(ctx);
            long clanId = ClanRepository.clanOf(me);
            if (clanId == 0) {
                ctx.json(ApiResponse.error("not_member"));
                return;
            }
            ctx.json(ApiResponse.ok(ClanController.chatJson(ClanRepository.chatHistory(clanId, 50))));
        });

        app.post(prefix + "/clan/chat", ctx -> {
            Player me = me(ctx, uuidOf);
            if (me == null) return;
            JsonObject o = CommunityController.body(ctx.body());
            long now = System.currentTimeMillis();
            OffGameChat.Check c = OffGameChat.check(me.uuid, str(o, "text"), now);
            if (!c.ok()) {
                ctx.json(ApiResponse.error(c.deny()));
                return;
            }
            ClanRepository.Posted p = ClanRepository.chat(me.uuid, me.nickname, c.text(), source, now);
            if (p.deny() != null) {
                ctx.json(ApiResponse.error(p.deny()));
                return;
            }
            for (ClanRepository.Member m : ClanRepository.members(p.clanId())) {
                if (!m.uuid().equalsIgnoreCase(me.uuid))
                    EventHub.INSTANCE.publishTo(m.uuid(), "clan", Map.of("kind", "chat", "from", me.nickname));
            }
            ctx.json(ApiResponse.ok(Map.of("id", p.id(), "text", c.text())));
        });
    }

    private static void history(Context ctx, String me, String rawOther) throws Exception {
        String other = CommunityController.uuid(rawOther == null ? "" : rawOther);
        List<Map<String, Object>> out = new ArrayList<>();
        for (FriendRepository.Dm d : FriendRepository.history(me, other, 50)) {
            Map<String, Object> m = SocialController.dmJson(d);
            m.put("mine", d.from().equalsIgnoreCase(me));
            out.add(m);
        }
        ctx.json(ApiResponse.ok(out));
    }

    private static Player me(Context ctx, Function<Context, String> uuidOf) throws Exception {
        Player me = players.byUuid(uuidOf.apply(ctx));
        if (me == null) ctx.json(ApiResponse.error("not_found"));
        return me;
    }

    private static String str(JsonObject o, String k) {
        return o != null && o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : "";
    }
}
