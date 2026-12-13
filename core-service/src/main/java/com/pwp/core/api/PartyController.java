package com.pwp.core.api;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.pwp.core.auth.WebAuth;
import com.pwp.core.db.DatabaseManager;
import com.pwp.core.db.FriendRepository;
import com.pwp.core.db.PlayerRepository;
import com.pwp.core.model.ApiResponse;
import com.pwp.core.model.Player;
import com.pwp.core.social.PartyHub;
import io.javalin.Javalin;
import io.javalin.http.Context;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Пати в core (волна 3Б, шаг H). Серверам (ключ, {@code AccessPolicy.SERVER_ONLY}): {@code POST /api/v1/party/state}
 * — опрос зеркала лобби, {@code POST /api/v1/party/action} — действие игрока. Кабинету сайта: {@code GET
 * /api/v1/me/party}, {@code POST /api/v1/me/party/{действие}} (uuid — только из веб-сессии). Правила — {@link
 * PartyHub} поверх {@code PartyBook}.
 */
public final class PartyController {
    /** Действия кабинета и лаунчера (у сервера те же). */
    static final Set<String> ACTIONS =
            Set.of("create", "invite", "answer", "join", "leave", "kick", "promote", "code", "disband", "lfg");

    /** Игрок по uuid сессии (шов для тестов). */
    interface Players {
        Player byUuid(String uuid) throws Exception;
    }

    static volatile Players players = PlayerRepository::findByUuid;

    public PartyController(Javalin app) {
        PartyHub.store = new PartyHub.Store() {
            @Override
            public String load() throws Exception {
                try (Connection c = DatabaseManager.getConnection();
                        PreparedStatement ps = c.prepareStatement("SELECT data FROM party_state WHERE id = 1");
                        ResultSet rs = ps.executeQuery()) {
                    return rs.next() ? rs.getString(1) : null;
                }
            }

            @Override
            public void save(String json, long now) throws Exception {
                try (Connection c = DatabaseManager.getConnection();
                        PreparedStatement ps = c.prepareStatement("INSERT INTO party_state (id, data, updated_at) VALUES (1, ?, ?) "
                                + "ON DUPLICATE KEY UPDATE data = VALUES(data), updated_at = VALUES(updated_at)")) {
                    ps.setString(1, json);
                    ps.setLong(2, now);
                    ps.executeUpdate();
                }
            }
        };
        PartyHub.lookup = name -> {
            Player p = CommunityController.byNickname(name);
            return p == null ? null : new String[] {p.uuid, p.nickname};
        };
        PartyHub.blocks = FriendRepository::blockedEither;
        PartyHub.gate = (a, t) ->
                com.pwp.core.db.PrivacyRepository.deny(a, t, com.pwp.api.social.Privacy.Field.PARTY_INVITES);
        routes(app);
        PartyHub.start();
    }

    /** Маршруты без базы (тесты подставляют хранилище сами). */
    static void routes(Javalin app) {
        app.post("/api/v1/party/state", ctx -> {
            JsonObject o = CommunityController.body(ctx.body());
            List<String> present = new ArrayList<>();
            if (o.has("present") && o.get("present").isJsonArray()) {
                JsonArray a = o.getAsJsonArray("present");
                for (int i = 0; i < a.size() && i < 1000; i++) {
                    JsonElement e = a.get(i);
                    if (e.isJsonPrimitive()) present.add(e.getAsString());
                }
            }
            int since = o.has("since") && o.get("since").isJsonPrimitive() ? o.get("since").getAsInt() : -1;
            ctx.json(ApiResponse.ok(PartyHub.state(present, since, System.currentTimeMillis())));
        });

        app.post("/api/v1/party/action", ctx -> {
            JsonObject o = CommunityController.body(ctx.body());
            String actor = CommunityController.uuid(str(o, "actor"));
            reply(ctx, PartyHub.act(actor, str(o, "actorName"), str(o, "action"), o, true, System.currentTimeMillis()));
        });

        personal(app, "/api/v1/me", WebAuth::uuid);
        personal(app, "/api/v1/launcher/social", LauncherSocial::uuid);
    }

    /** Пати человека: кабинет сайта и лаунчер (волна 3Б K) — один обработчик, uuid только из сессии. */
    static void personal(Javalin app, String prefix, java.util.function.Function<Context, String> uuidOf) {
        app.get(prefix + "/party", ctx -> ctx.json(ApiResponse.ok(PartyHub.view(uuidOf.apply(ctx), System.currentTimeMillis()))));
        // свой статус целиком (волна 3Б, M): то же, что видит друг, — из него лаунчер строит Discord
        app.get(prefix + "/status", ctx -> {
            Player me = players.byUuid(uuidOf.apply(ctx));
            if (me == null) {
                ctx.json(ApiResponse.error("not_found"));
                return;
            }
            ctx.json(ApiResponse.ok(status(me, System.currentTimeMillis())));
        });
        app.post(prefix + "/party/{action}", ctx -> {
            Player me = players.byUuid(uuidOf.apply(ctx));
            if (me == null) {
                ctx.json(ApiResponse.error("not_found"));
                return;
            }
            act(ctx, me.uuid, me.nickname, ctx.pathParam("action"));
        });
    }

    /**
     * Свой статус: место как видит друг ({@code Presence.put}, свой — {@code CLOSE}), теги и ник с тегом клана. Сервера
     * и стороны в ответе нет — Discord видят все.
     */
    static Map<String, Object> status(Player me, long now) throws Exception {
        Map<String, Object> m = new java.util.LinkedHashMap<>();
        com.pwp.core.social.Presence.put(m, me.uuid, com.pwp.api.social.Privacy.Relation.SELF, now);
        m.remove("server");
        m.put("name", me.nickname);
        m.put("clan", clanTag.of(me.uuid));
        m.put("verified", me.telegramId != null);
        String code = PartyHub.partyCode(me.uuid);
        // id пати для Discord — непрозрачный: сам код пати (по нему входят) наружу не уходит
        if (!code.isEmpty()) m.put("partyId", partyId(code));
        return m;
    }

    /** Ключ id пати для Discord: HMAC кода — по id код не восстановить (ключ живёт до перезапуска core). */
    private static final byte[] PARTY_KEY = new byte[32];

    static {
        new java.security.SecureRandom().nextBytes(PARTY_KEY);
    }

    static String partyId(String code) throws Exception {
        javax.crypto.Mac mac = javax.crypto.Mac.getInstance("HmacSHA256");
        mac.init(new javax.crypto.spec.SecretKeySpec(PARTY_KEY, "HmacSHA256"));
        byte[] h = mac.doFinal(code.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 8; i++) b.append(String.format("%02x", h[i]));
        return b.toString();
    }

    /** Тег клана по uuid (шов для тестов). */
    interface ClanTag {
        String of(String uuid) throws Exception;
    }

    static volatile ClanTag clanTag =
            uuid -> com.pwp.core.db.ClanRepository.tags(java.util.List.of(uuid)).getOrDefault(uuid, "");

    /** Действие человека из кабинета или лаунчера: цель — только ник из базы. */
    static void act(Context ctx, String uuid, String name, String action) throws Exception {
        if (!ACTIONS.contains(action)) {
            ctx.json(ApiResponse.error("unknown"));
            return;
        }
        JsonObject o = CommunityController.body(ctx.body());
        o.remove("bot"); // флаг болванчика — только от сервера
        reply(ctx, PartyHub.act(uuid, name, action, o, false, System.currentTimeMillis()));
    }

    private static void reply(Context ctx, PartyHub.Result r) {
        if (r.ok()) ctx.json(ApiResponse.ok(r.targetName() == null ? Map.of() : Map.of("name", r.targetName())));
        else ctx.json(ApiResponse.error(r.code()));
    }

    private static String str(JsonObject o, String k) {
        return o != null && o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : "";
    }
}
