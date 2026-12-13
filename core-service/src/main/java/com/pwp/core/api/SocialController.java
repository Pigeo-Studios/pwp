package com.pwp.core.api;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.pwp.api.social.SocialConfig;
import com.pwp.core.db.FriendRepository;
import com.pwp.core.db.SocialConfigStore;
import com.pwp.core.model.ApiResponse;
import com.pwp.core.model.Player;
import com.pwp.core.social.Presence;
import com.pwp.core.social.SocialEvents;
import io.javalin.Javalin;
import io.javalin.http.Context;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Друзья, ЛС, лента сообщества и настройки сообщества ({@code docs/SOCIAL_PLAN.md} §6). {@code /api/v1/social/*} — только
 * игровые серверы и бот по API-ключу ({@code AccessPolicy.SERVER_ONLY}): сервер сам проверил игрока и прогнал текст
 * через фильтр чата. Отказ — {@code error} = код ({@code pwp_core.friend.deny.<код>} в моде).
 *
 * <ul>
 *   <li>{@code GET  /api/v1/social/config} — настройки ({@code values})
 *   <li>{@code GET  /api/v1/social/friends/{uuid}} — друзья со статусом, заявки, блок, «Недавние»
 *   <li>{@code POST /api/v1/social/friends/request} {uuid, target (ник) | targetUuid}
 *   <li>{@code POST /api/v1/social/friends/answer} {uuid, from, accept} · {@code /cancel|remove|block|unblock} {uuid,
 *       target}
 *   <li>{@code POST /api/v1/social/dm} {uuid, name, to, text} · {@code GET /api/v1/social/dm/{uuid}/{other}}
 *   <li>{@code POST /api/v1/social/feed} {uuids, afterDm, afterEvent} — новые ЛС и события для онлайна сервера
 *   <li>{@code POST /api/v1/social/relations} {uuids} — друзья и блок-листы (бонус «вместе», фильтр чата)
 *   <li>админ: {@code GET /api/v1/admin/social/config}, {@code POST /api/v1/admin/social/config} {key, value, by}
 * </ul>
 */
public class SocialController {
    public SocialController(Javalin app) {
        app.get("/api/v1/social/config", ctx -> ctx.json(ApiResponse.ok(Map.of("values", SocialConfigStore.get().toMap()))));

        app.get("/api/v1/admin/social/config", ctx -> {
            List<Map<String, Object>> fields = new ArrayList<>();
            SocialConfig cfg = SocialConfigStore.get();
            for (SocialConfig.Field f : SocialConfig.FIELDS) {
                Map<String, Object> x = new LinkedHashMap<>();
                x.put("key", f.key());
                x.put("group", f.group().name());
                x.put("def", f.def());
                x.put("min", f.min());
                x.put("max", f.max());
                x.put("flag", f.flag());
                x.put("value", cfg.get(f.key()));
                fields.add(x);
            }
            ctx.json(ApiResponse.ok(Map.of("fields", fields)));
        });

        app.post("/api/v1/admin/social/config", ctx -> {
            JsonObject o = CommunityController.body(ctx.body());
            String key = str(o, "key");
            JsonElement v = o.get("value");
            if (v == null || !v.isJsonPrimitive()) {
                ctx.json(ApiResponse.error("range"));
                return;
            }
            int value = v.getAsJsonPrimitive().isBoolean() ? (v.getAsBoolean() ? 1 : 0) : v.getAsInt();
            String deny = SocialConfigStore.set(key, value, CommunityController.clip(str(o, "by"), 32), now());
            ctx.json(deny != null ? ApiResponse.error(deny) : ApiResponse.ok(Map.of("values", SocialConfigStore.get().toMap())));
        });

        app.get("/api/v1/social/friends/{uuid}", ctx ->
                ctx.json(ApiResponse.ok(friendsView(CommunityController.uuid(ctx.pathParam("uuid"))))));

        app.post("/api/v1/social/friends/request", ctx -> {
            JsonObject o = CommunityController.body(ctx.body());
            ctx.json(requestFriend(CommunityController.uuid(str(o, "uuid")), str(o, "name"), str(o, "targetUuid"), str(o, "target")));
        });

        app.post("/api/v1/social/friends/answer", ctx -> {
            JsonObject o = CommunityController.body(ctx.body());
            String uuid = CommunityController.uuid(str(o, "uuid"));
            String from = CommunityController.uuid(str(o, "from"));
            boolean accept = o.has("accept") && o.get("accept").isJsonPrimitive() && o.get("accept").getAsBoolean();
            reply(ctx, answerFriend(uuid, str(o, "name"), from, accept));
        });
        app.post("/api/v1/social/friends/cancel", ctx -> {
            JsonObject o = CommunityController.body(ctx.body());
            reply(ctx, FriendRepository.cancel(CommunityController.uuid(str(o, "uuid")), CommunityController.uuid(str(o, "target"))));
        });

        app.post("/api/v1/social/friends/remove", ctx -> {
            JsonObject o = CommunityController.body(ctx.body());
            reply(ctx, FriendRepository.remove(CommunityController.uuid(str(o, "uuid")), CommunityController.uuid(str(o, "target"))));
        });

        app.post("/api/v1/social/friends/block", ctx -> {
            JsonObject o = CommunityController.body(ctx.body());
            String uuid = CommunityController.uuid(str(o, "uuid"));
            String target = targetUuid(o);
            if (target == null) {
                ctx.json(ApiResponse.error("not_found"));
                return;
            }
            reply(ctx, FriendRepository.block(uuid, target, now()));
        });

        app.post("/api/v1/social/friends/unblock", ctx -> {
            JsonObject o = CommunityController.body(ctx.body());
            reply(ctx, FriendRepository.unblock(CommunityController.uuid(str(o, "uuid")), CommunityController.uuid(str(o, "target"))));
        });

        app.post("/api/v1/social/dm", ctx -> {
            JsonObject o = CommunityController.body(ctx.body());
            String uuid = CommunityController.uuid(str(o, "uuid"));
            String to = targetUuid(o, "to");
            if (to == null) {
                ctx.json(ApiResponse.error("not_found"));
                return;
            }
            FriendRepository.Sent s = FriendRepository.dm(uuid, CommunityController.name(str(o, "name")), to, str(o, "text"), now());
            ctx.json(s.deny() != null ? ApiResponse.error(s.deny()) : ApiResponse.ok(Map.of("id", s.id(), "to", to)));
        });

        app.get("/api/v1/social/dm/{uuid}/{other}", ctx -> {
            String a = CommunityController.uuid(ctx.pathParam("uuid"));
            String b = CommunityController.uuid(ctx.pathParam("other"));
            List<Map<String, Object>> out = new ArrayList<>();
            for (FriendRepository.Dm d : FriendRepository.history(a, b, 50)) out.add(dmJson(d));
            ctx.json(ApiResponse.ok(out));
        });

        app.post("/api/v1/social/feed", ctx -> {
            JsonObject o = CommunityController.body(ctx.body());
            Set<String> uuids = uuids(o);
            long afterDm = num(o, "afterDm", -1);
            long afterEvent = num(o, "afterEvent", -1);
            Map<String, Object> m = new LinkedHashMap<>();
            if (afterDm < 0 || afterEvent < 0) {
                // первый опрос сервера: только «с какого места ждать»
                m.put("lastDm", FriendRepository.lastDmId());
                m.put("lastEvent", SocialEvents.last());
                m.put("dms", List.of());
                m.put("events", List.of());
                ctx.json(ApiResponse.ok(m));
                return;
            }
            List<FriendRepository.Dm> dms = FriendRepository.dmFeed(uuids, afterDm);
            List<Map<String, Object>> dmOut = new ArrayList<>();
            for (FriendRepository.Dm d : dms) dmOut.add(dmJson(d));
            m.put("lastDm", dms.isEmpty() ? afterDm : dms.get(dms.size() - 1).id());
            List<SocialEvents.Event> evs = SocialEvents.after(afterEvent, 200);
            List<Map<String, Object>> evOut = new ArrayList<>();
            boolean toasts = SocialConfigStore.get().on(SocialConfig.FRIEND_TOAST);
            Map<String, Set<String>> friendsOf = new LinkedHashMap<>();
            for (SocialEvents.Event e : evs) {
                if (e.target() != null) {
                    if (uuids.contains(e.target())) evOut.add(eventJson(e, e.target()));
                    continue;
                }
                if (!toasts) continue;
                Set<String> fr = friendsOf.get(e.actor());
                if (fr == null) {
                    fr = FriendRepository.friendIds(e.actor());
                    friendsOf.put(e.actor(), fr);
                }
                for (String u : fr) if (uuids.contains(u)) evOut.add(eventJson(e, u));
            }
            m.put("lastEvent", evs.isEmpty() ? afterEvent : evs.get(evs.size() - 1).id());
            m.put("dms", dmOut);
            m.put("events", evOut);
            ctx.json(ApiResponse.ok(m));
        });

        app.post("/api/v1/social/relations", ctx -> {
            Set<String> uuids = uuids(CommunityController.body(ctx.body()));
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("friends", FriendRepository.friendIds(uuids));
            Map<String, Set<String>> blocked = new LinkedHashMap<>();
            for (String u : uuids) {
                Set<String> b = FriendRepository.blockedBy(u);
                if (!b.isEmpty()) blocked.put(u, b);
            }
            m.put("blocked", blocked);
            ctx.json(ApiResponse.ok(m));
        });
    }

    private static Map<String, Object> dmJson(FriendRepository.Dm d) {
        Map<String, Object> x = new LinkedHashMap<>();
        x.put("id", d.id());
        x.put("from", d.from());
        x.put("fromName", d.fromName());
        x.put("to", d.to());
        x.put("text", d.text());
        x.put("at", d.createdAt());
        return x;
    }

    private static Map<String, Object> eventJson(SocialEvents.Event e, String to) {
        Map<String, Object> x = new LinkedHashMap<>();
        x.put("id", e.id());
        x.put("kind", e.kind());
        x.put("actor", e.actor());
        x.put("actorName", e.actorName());
        x.put("to", to);
        return x;
    }

    /** uuid цели: поле {@code target} — uuid или ник. */
    private static String targetUuid(JsonObject o) throws java.sql.SQLException {
        return targetUuid(o, "target");
    }

    private static String targetUuid(JsonObject o, String field) throws java.sql.SQLException {
        String raw = str(o, field);
        if (raw.length() == 36) return CommunityController.uuid(raw);
        Player p = CommunityController.byNickname(raw);
        return p == null ? null : p.uuid.toLowerCase(java.util.Locale.ROOT);
    }

    private static Set<String> uuids(JsonObject o) {
        Set<String> out = new LinkedHashSet<>();
        JsonElement arr = o.get("uuids");
        if (arr != null && arr.isJsonArray()) {
            for (JsonElement e : arr.getAsJsonArray()) {
                if (out.size() >= 500) break;
                if (e.isJsonPrimitive()) out.add(CommunityController.uuid(e.getAsString()).toLowerCase(java.util.Locale.ROOT));
            }
        }
        return out;
    }

    /** Ник для тоста: неверный — пусто (сервер подставит свой). */
    private static String safeName(String s) {
        try {
            return CommunityController.name(s);
        } catch (RuntimeException e) {
            return "";
        }
    }

    static void reply(Context ctx, String deny) {
        ctx.json(deny != null ? ApiResponse.error(deny) : ApiResponse.ok(Map.of()));
    }

    private static String str(JsonObject o, String k) {
        JsonElement e = o.get(k);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : "";
    }

    private static long num(JsonObject o, String k, long def) {
        JsonElement e = o.get(k);
        try {
            return e != null && e.isJsonPrimitive() ? e.getAsLong() : def;
        } catch (NumberFormatException ex) {
            return def;
        }
    }

    private static long now() {
        return System.currentTimeMillis();
    }

    /** Друзья, заявки и блок игрока с присутствием (игра, лобби, матч) — общий вид для игры и личного кабинета. */
    static Map<String, Object> friendsView(String uuid) throws java.sql.SQLException {
        Map<String, Object> m = FriendRepository.me(uuid);
        long now = now();
        Object list = m.get("friends");
        if (list instanceof List<?> l) {
            for (Object e : l) {
                @SuppressWarnings("unchecked")
                Map<String, Object> f = (Map<String, Object>) e;
                Presence.Where w = Presence.of(String.valueOf(f.get("uuid")), now);
                f.put("status", w == null ? "OFFLINE" : w.lobby() ? "LOBBY" : "MATCH");
                if (w != null && !w.lobby()) {
                    f.put("server", w.server());
                    f.put("map", w.map());
                    f.put("mode", w.mode());
                }
            }
        }
        SocialConfig cfg = SocialConfigStore.get();
        m.put("maxFriends", cfg.get(SocialConfig.FRIENDS_MAX));
        m.put("dm", cfg.on(SocialConfig.DIRECT_MESSAGES));
        return m;
    }

    /** Заявка в друзья по uuid или по нику; {@code myName} — имя для события получателю. */
    static ApiResponse requestFriend(String uuid, String myName, String targetUuid, String targetNick)
            throws java.sql.SQLException {
        String target = targetUuid == null ? "" : targetUuid;
        boolean bot = false;
        if (target.isEmpty()) {
            Player p = CommunityController.byNickname(targetNick);
            if (p == null) return ApiResponse.error("not_found");
            target = p.uuid;
            bot = p.nickname != null && p.nickname.startsWith("BOT_");
        } else {
            target = CommunityController.uuid(target);
        }
        FriendRepository.Requested r = FriendRepository.request(uuid, target, bot, now());
        if (r.deny() != null) return ApiResponse.error(r.deny());
        SocialEvents.direct(r.accepted() ? "accepted" : "request", uuid, safeName(myName), r.target(), now());
        return ApiResponse.ok(Map.of("accepted", r.accepted(), "target", r.target(), "name", r.targetName()));
    }

    /** Ответ на заявку; принятая — событие отправителю. null — готово, иначе код отказа. */
    static String answerFriend(String uuid, String myName, String from, boolean accept) throws java.sql.SQLException {
        String deny = FriendRepository.answer(uuid, from, accept, now());
        if (deny == null && accept) SocialEvents.direct("accepted", uuid, safeName(myName), from, now());
        return deny;
    }
}
