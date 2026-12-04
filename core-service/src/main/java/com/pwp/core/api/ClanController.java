package com.pwp.core.api;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.pwp.api.social.ClanRules;
import com.pwp.core.db.ClanRepository;
import com.pwp.core.db.PlayerRepository;
import com.pwp.core.db.XpRepository;
import com.pwp.core.model.ApiResponse;
import com.pwp.core.model.Player;
import io.javalin.Javalin;
import io.javalin.http.BadRequestResponse;
import io.javalin.http.Context;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Кланы ({@code docs/SOCIAL_PLAN.md} §2). Всё под {@code /api/v1/clans/*} — только игровые серверы по API-ключу
 * ({@code AccessPolicy.SERVER_ONLY}): сервер сам проверил игрока и фильтр чата. Отказ — {@code error} = код
 * ({@code pwp_core.clan.deny.<код>} в моде).
 *
 * <ul>
 *   <li>{@code GET  /api/v1/clans/me/{uuid}} — клан игрока, его приглашения/заявки, уровень, кулдаун
 *   <li>{@code GET  /api/v1/clans/list?q=} — кланы (рейтинг сезона), поиск по тегу/имени
 *   <li>{@code POST /api/v1/clans/tags} {uuids:[…]} → {uuid: tag}
 *   <li>{@code POST /api/v1/clans/create} {uuid, tag, name}
 *   <li>{@code POST /api/v1/clans/invite} {uuid, target} (ник) · {@code /apply} {uuid, tag}
 *   <li>{@code POST /api/v1/clans/answer} {uuid, id, accept}
 *   <li>{@code POST /api/v1/clans/member} {uuid, target (uuid), action: kick|promote|demote|transfer}
 *   <li>{@code POST /api/v1/clans/leave|disband} {uuid} · {@code /edit} {uuid, description?, recruiting?}
 *   <li>{@code POST /api/v1/clans/rename} {uuid, tag, name} — на модерацию
 *   <li>{@code POST /api/v1/clans/chat} {uuid, name, text} · {@code GET /api/v1/clans/chat/{clanId}} — история
 *   <li>{@code GET  /api/v1/clans/chat-feed?clans=1,2&after=N} — новые сообщения (опрос серверов)
 *   <li>админ: {@code GET /api/v1/admin/clans/renames}, {@code POST /api/v1/admin/clans/{id}/rename} {approve, by},
 *       {@code POST /api/v1/admin/clans/disband} {tag, by}
 *   <li>публично: {@code GET /api/v1/public/clans}, {@code GET /api/v1/public/clan/{tag}} — без uuid
 * </ul>
 */
public class ClanController {
    public ClanController(Javalin app) {
        app.get("/api/v1/clans/me/{uuid}", ctx -> {
            String uuid = CommunityController.uuid(ctx.pathParam("uuid"));
            ctx.json(ApiResponse.ok(ClanRepository.me(uuid, now())));
        });

        app.get("/api/v1/clans/list", ctx -> ctx.json(ApiResponse.ok(ClanRepository.list(query(ctx), 100, now()))));

        app.post("/api/v1/clans/tags", ctx -> {
            JsonObject o = CommunityController.body(ctx.body());
            Set<String> uuids = new LinkedHashSet<>();
            JsonElement arr = o.get("uuids");
            if (arr != null && arr.isJsonArray()) {
                for (JsonElement e : arr.getAsJsonArray()) {
                    if (uuids.size() >= 200) break;
                    if (e.isJsonPrimitive()) uuids.add(CommunityController.uuid(e.getAsString()));
                }
            }
            ctx.json(ApiResponse.ok(ClanRepository.tags(uuids)));
        });

        app.post("/api/v1/clans/create", ctx -> {
            JsonObject o = CommunityController.body(ctx.body());
            String uuid = CommunityController.uuid(str(o, "uuid"));
            PlayerRepository.ensurePlayerExists(uuid);
            ClanRepository.Created r = ClanRepository.create(uuid, str(o, "tag"), str(o, "name"), level(uuid), now());
            ctx.json(r.deny() != null ? ApiResponse.error(r.deny()) : ApiResponse.ok(Map.of("id", r.id())));
        });

        app.post("/api/v1/clans/invite", ctx -> {
            JsonObject o = CommunityController.body(ctx.body());
            String uuid = CommunityController.uuid(str(o, "uuid"));
            Player target = CommunityController.byNickname(str(o, "target"));
            if (target == null) {
                ctx.json(ApiResponse.error("no_player"));
                return;
            }
            String deny = ClanRepository.invite(uuid, target.uuid, now());
            reply(ctx, deny, Map.of("target", target.uuid, "name", target.nickname));
        });

        app.post("/api/v1/clans/apply", ctx -> {
            JsonObject o = CommunityController.body(ctx.body());
            String uuid = CommunityController.uuid(str(o, "uuid"));
            PlayerRepository.ensurePlayerExists(uuid);
            reply(ctx, ClanRepository.apply(uuid, str(o, "tag"), now()), Map.of());
        });

        app.post("/api/v1/clans/answer", ctx -> {
            JsonObject o = CommunityController.body(ctx.body());
            String uuid = CommunityController.uuid(str(o, "uuid"));
            long id = o.has("id") && o.get("id").isJsonPrimitive() ? o.get("id").getAsLong() : 0;
            boolean accept = o.has("accept") && o.get("accept").isJsonPrimitive() && o.get("accept").getAsBoolean();
            ClanRepository.Answered a = ClanRepository.answer(uuid, id, accept, now());
            if (a.deny() != null) {
                ctx.json(ApiResponse.error(a.deny()));
                return;
            }
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("joined", a.joined());
            if (a.request() != null) {
                m.put("player", a.request().uuid());
                m.put("clanTag", a.request().tag());
                m.put("kind", a.request().kind());
            }
            ctx.json(ApiResponse.ok(m));
        });

        app.post("/api/v1/clans/member", ctx -> {
            JsonObject o = CommunityController.body(ctx.body());
            String uuid = CommunityController.uuid(str(o, "uuid"));
            String target = CommunityController.uuid(str(o, "target"));
            ClanRules.Action action =
                    switch (str(o, "action").toLowerCase(Locale.ROOT)) {
                        case "kick" -> ClanRules.Action.KICK;
                        case "promote" -> ClanRules.Action.PROMOTE;
                        case "demote" -> ClanRules.Action.DEMOTE;
                        case "transfer" -> ClanRules.Action.TRANSFER;
                        default -> throw new BadRequestResponse("bad action");
                    };
            reply(ctx, ClanRepository.member(uuid, target, action, now()), Map.of("target", target));
        });

        app.post("/api/v1/clans/leave", ctx -> {
            String uuid = CommunityController.uuid(str(CommunityController.body(ctx.body()), "uuid"));
            reply(ctx, ClanRepository.leave(uuid, now()), Map.of());
        });

        app.post("/api/v1/clans/disband", ctx -> {
            String uuid = CommunityController.uuid(str(CommunityController.body(ctx.body()), "uuid"));
            reply(ctx, ClanRepository.disband(uuid, now()), Map.of());
        });

        app.post("/api/v1/clans/edit", ctx -> {
            JsonObject o = CommunityController.body(ctx.body());
            String uuid = CommunityController.uuid(str(o, "uuid"));
            String desc = o.has("description") ? str(o, "description") : null;
            Boolean rec = o.has("recruiting") && o.get("recruiting").isJsonPrimitive()
                    ? o.get("recruiting").getAsBoolean()
                    : null;
            reply(ctx, ClanRepository.edit(uuid, desc, rec), Map.of());
        });

        app.post("/api/v1/clans/rename", ctx -> {
            JsonObject o = CommunityController.body(ctx.body());
            String uuid = CommunityController.uuid(str(o, "uuid"));
            reply(ctx, ClanRepository.rename(uuid, str(o, "tag"), str(o, "name"), now()), Map.of());
        });

        app.post("/api/v1/clans/chat", ctx -> {
            JsonObject o = CommunityController.body(ctx.body());
            String uuid = CommunityController.uuid(str(o, "uuid"));
            String name = CommunityController.name(str(o, "name"));
            ClanRepository.Posted p = ClanRepository.chat(uuid, name, str(o, "text"), now());
            ctx.json(p.deny() != null
                    ? ApiResponse.error(p.deny())
                    : ApiResponse.ok(Map.of("id", p.id(), "clanId", p.clanId())));
        });

        app.get("/api/v1/clans/chat/{clanId}", ctx -> {
            long id = parseLong(ctx.pathParam("clanId"), 0);
            ctx.json(ApiResponse.ok(chatJson(ClanRepository.chatHistory(id, 50))));
        });

        app.get("/api/v1/clans/chat-feed", ctx -> {
            long after = parseLong(ctx.queryParam("after"), -1);
            if (after < 0) {
                // первый опрос сервера: только «с какого id ждать»
                ctx.json(ApiResponse.ok(Map.of("last", ClanRepository.lastChatId(), "messages", List.of())));
                return;
            }
            List<Long> clans = new ArrayList<>();
            String raw = ctx.queryParam("clans");
            if (raw != null) {
                for (String s : raw.split(",")) {
                    long id = parseLong(s, 0);
                    if (id > 0 && clans.size() < 500) clans.add(id);
                }
            }
            List<ClanRepository.Chat> msgs = ClanRepository.chatFeed(clans, after);
            long last = msgs.isEmpty() ? after : msgs.get(msgs.size() - 1).id();
            ctx.json(ApiResponse.ok(Map.of("last", last, "messages", chatJson(msgs))));
        });

        // ── модерация ──
        app.get("/api/v1/admin/clans/renames", ctx -> {
            List<Map<String, Object>> out = new ArrayList<>();
            for (ClanRepository.Clan c : ClanRepository.pendingRenames()) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", c.id());
                m.put("tag", c.tag());
                m.put("name", c.name());
                m.put("pendingTag", c.pendingTag());
                m.put("pendingName", c.pendingName());
                m.put("pendingAt", c.pendingAt());
                out.add(m);
            }
            ctx.json(ApiResponse.ok(out));
        });

        app.post("/api/v1/admin/clans/{id}/rename", ctx -> {
            JsonObject o = CommunityController.body(ctx.body());
            long id = parseLong(ctx.pathParam("id"), 0);
            boolean approve = o.has("approve") && o.get("approve").isJsonPrimitive() && o.get("approve").getAsBoolean();
            String deny = ClanRepository.decideRename(id, approve, CommunityController.clip(str(o, "by"), 32), now());
            String leader = deny == null ? ClanRepository.leaderOf(id) : null;
            reply(ctx, deny, leader == null ? Map.of() : Map.of("leader", leader));
        });

        app.post("/api/v1/admin/clans/disband", ctx -> {
            JsonObject o = CommunityController.body(ctx.body());
            ClanRepository.Clan clan = ClanRepository.byTag(str(o, "tag"));
            boolean ok = clan != null
                    && ClanRepository.adminDisband(clan.id(), CommunityController.clip(str(o, "by"), 32), now());
            reply(ctx, ok ? null : "no_clan", Map.of());
        });

        // ── сайт ──
        app.get("/api/v1/public/clans", ctx -> {
            String q = query(ctx);
            if (!q.isEmpty()) {
                ctx.json(ApiResponse.ok(ClanRepository.list(q, 50, now())));
                return;
            }
            Object list = PublicController.CACHE.get("clans", () -> {
                try {
                    return ClanRepository.list("", 100, now());
                } catch (java.sql.SQLException e) {
                    throw new IllegalStateException(e);
                }
            });
            ctx.json(ApiResponse.ok(list));
        });

        app.get("/api/v1/public/clan/{tag}", ctx -> {
            String tag = ClanRules.normalizeTag(ctx.pathParam("tag"));
            Map<String, Object> m = tag == null ? null : ClanRepository.publicPage(tag, now());
            if (m == null) {
                ctx.status(404).json(ApiResponse.error("clan not found"));
                return;
            }
            Object id = m.remove("internalId");
            m.put("tournaments", id instanceof Long l ? com.pwp.core.db.TournamentRepository.clanHistory(l) : List.of());
            ctx.json(ApiResponse.ok(m));
        });
    }

    private static void reply(Context ctx, String deny, Map<String, ?> data) {
        ctx.json(deny != null ? ApiResponse.error(deny) : ApiResponse.ok(data));
    }

    private static List<Map<String, Object>> chatJson(List<ClanRepository.Chat> msgs) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (ClanRepository.Chat c : msgs) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", c.id());
            m.put("clanId", c.clanId());
            m.put("name", c.name());
            m.put("text", c.text());
            m.put("at", c.createdAt());
            out.add(m);
        }
        return out;
    }

    /** Уровень игрока ({@code player_xp.level}); нет записи — 1. */
    static int level(String uuid) {
        try {
            XpRepository.XpData d = XpRepository.get(uuid);
            return d == null ? 1 : d.level;
        } catch (Exception e) {
            org.slf4j.LoggerFactory.getLogger(ClanController.class).warn("Уровень {} не прочитан: {}", uuid, e.getMessage());
            return 1;
        }
    }

    private static String query(Context ctx) {
        String q = ctx.queryParam("q");
        if (q == null) return "";
        q = q.trim();
        return q.length() > 24 ? q.substring(0, 24) : q;
    }

    private static String str(JsonObject o, String k) {
        JsonElement e = o.get(k);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : "";
    }

    private static long parseLong(String s, long def) {
        if (s == null) return def;
        try {
            return Long.parseLong(s.trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private static long now() {
        return System.currentTimeMillis();
    }
}
