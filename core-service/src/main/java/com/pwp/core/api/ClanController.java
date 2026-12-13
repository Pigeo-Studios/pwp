package com.pwp.core.api;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.pwp.api.social.ClanAdminRules;
import com.pwp.api.social.ClanRules;
import com.pwp.core.db.ClanAdminRepository;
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
 *   <li>{@code POST /api/v1/clans/invite} {uuid, target} (ник) · {@code /apply} {uuid, tag, message?} → {joined}
 *   <li>{@code POST /api/v1/clans/answer} {uuid, id, accept}
 *   <li>{@code POST /api/v1/clans/member} {uuid, target (uuid), action: kick|promote|demote|transfer|mute|unmute,
 *       minutes?} — права {@code ClanPermissions}
 *   <li>{@code POST /api/v1/clans/leave|disband} {uuid} · {@code /edit} {uuid, description?, recruiting?, policy?,
 *       minLevel?} · {@code /motd} {uuid, text} · {@code GET /api/v1/clans/journal/{uuid}} — журнал (офицер+)
 *   <li>{@code POST /api/v1/clans/rename} {uuid, tag, name} — на модерацию
 *   <li>{@code POST /api/v1/clans/chat} {uuid, name, text} · {@code GET /api/v1/clans/chat/{clanId}} — история
 *   <li>{@code GET  /api/v1/clans/chat-feed?clans=1,2&after=N} — новые сообщения (опрос серверов)
 *   <li>админ: {@code GET /api/v1/admin/clans/renames}, {@code POST /api/v1/admin/clans/{id}/rename} {approve, by},
 *       {@code POST /api/v1/admin/clans/disband} {tag, by}
 *   <li>модерация кланов: {@code GET /api/v1/admin/clans/search?q=}, {@code GET /api/v1/admin/clans/card/{id}},
 *       {@code POST /api/v1/admin/clans/action} {id, op ({@code ClanAdminRules.Op}), reason, target?, role?, minutes?,
 *       tag?, name?, on?, leaderName?, by?, level?}
 *   <li>публично: {@code GET /api/v1/public/clans}, {@code GET /api/v1/public/clan/{tag}} — без uuid
 * </ul>
 */
public class ClanController {
    /** Уровень модератора: сессия веб-модерации — по роли игрока, ключ игрового сервера — поле {@code level}. */
    static ClanAdminRules.Level adminLevel(Context ctx, JsonObject o) throws java.sql.SQLException {
        Object admin = ctx.attribute("adminUuid");
        if (admin != null) {
            Player p = PlayerRepository.findByUuid(admin.toString());
            ClanAdminRules.Level l = p == null ? null : ClanAdminRepository.levelOfRole(p.role);
            if (l == null) throw new io.javalin.http.UnauthorizedResponse("not an admin");
            return l;
        }
        return ClanAdminRepository.levelOf(str(o, "level"));
    }

    public ClanController(Javalin app) {
        app.get("/api/v1/clans/me/{uuid}", ctx -> {
            String uuid = CommunityController.uuid(ctx.pathParam("uuid"));
            long now = now();
            Map<String, Object> me = ClanRepository.me(uuid, now);
            withPresence(me, now);
            ctx.json(ApiResponse.ok(me));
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
            // создать клан — только проверенный аккаунт (Telegram 1 к 1, AccountTrust); вступить может любой
            String trust = com.pwp.api.security.AccountTrust.deny(PlayerRepository.isVerified(uuid),
                    com.pwp.api.security.AccountTrust.Feature.CREATE_CLAN);
            if (trust != null) {
                ctx.json(ApiResponse.error(trust));
                return;
            }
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
            // заблокировал приглашающего (или тот его) — приглашение не дойдёт (docs/SOCIAL_PLAN.md §6.2)
            String deny = com.pwp.core.db.FriendRepository.blockedEither(uuid, target.uuid)
                    ? "blocked"
                    : ClanRepository.invite(uuid, target.uuid, now());
            reply(ctx, deny, Map.of("target", target.uuid, "name", target.nickname));
        });

        app.post("/api/v1/clans/apply", ctx -> {
            JsonObject o = CommunityController.body(ctx.body());
            String uuid = CommunityController.uuid(str(o, "uuid"));
            PlayerRepository.ensurePlayerExists(uuid);
            String message = o.has("message") ? str(o, "message") : "";
            ClanRepository.Applied a = ClanRepository.apply(uuid, str(o, "tag"), message, level(uuid), now());
            reply(ctx, a.deny(), Map.of("joined", a.joined()));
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
                        case "mute" -> ClanRules.Action.MUTE;
                        case "unmute" -> ClanRules.Action.UNMUTE;
                        default -> throw new BadRequestResponse("bad action");
                    };
            int minutes = o.has("minutes") && o.get("minutes").isJsonPrimitive() ? o.get("minutes").getAsInt() : 0;
            reply(ctx, ClanRepository.member(uuid, target, action, minutes, now()), Map.of("target", target));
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
            Integer policy = o.has("policy") && o.get("policy").isJsonPrimitive() ? o.get("policy").getAsInt() : null;
            Integer minLevel =
                    o.has("minLevel") && o.get("minLevel").isJsonPrimitive() ? o.get("minLevel").getAsInt() : null;
            if (policy == null && minLevel == null) reply(ctx, ClanRepository.edit(uuid, desc, rec), Map.of());
            else reply(ctx, ClanRepository.settings(uuid, desc, policy, minLevel, now()), Map.of());
        });

        app.post("/api/v1/clans/motd", ctx -> {
            JsonObject o = CommunityController.body(ctx.body());
            String uuid = CommunityController.uuid(str(o, "uuid"));
            reply(ctx, ClanRepository.setMotd(uuid, str(o, "text"), now()), Map.of());
        });

        app.get("/api/v1/clans/journal/{uuid}", ctx -> {
            String uuid = CommunityController.uuid(ctx.pathParam("uuid"));
            Map<String, Object> j = ClanRepository.journal(uuid);
            Object err = j.get("error");
            ctx.json(err != null ? ApiResponse.error(err.toString()) : ApiResponse.ok(j));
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
            long id = Params.longOr(ctx.pathParam("clanId"), 0);
            ctx.json(ApiResponse.ok(chatJson(ClanRepository.chatHistory(id, 50))));
        });

        app.get("/api/v1/clans/chat-feed", ctx -> {
            long after = Params.longOr(ctx.queryParam("after"), -1);
            if (after < 0) {
                // первый опрос сервера: только «с какого id ждать»
                ctx.json(ApiResponse.ok(Map.of("last", ClanRepository.lastChatId(), "messages", List.of())));
                return;
            }
            List<Long> clans = new ArrayList<>();
            String raw = ctx.queryParam("clans");
            if (raw != null) {
                for (String s : raw.split(",")) {
                    long id = Params.longOr(s, 0);
                    if (id > 0 && clans.size() < 500) clans.add(id);
                }
            }
            List<ClanRepository.Chat> msgs = ClanRepository.chatFeed(clans, after);
            long last = msgs.isEmpty() ? after : msgs.get(msgs.size() - 1).id();
            ctx.json(ApiResponse.ok(Map.of("last", last, "messages", chatJson(msgs))));
        });

        // ── «Соц-2»: цвет тега, вызовы, Discord (docs/SOCIAL_PLAN.md §6) ──
        app.post("/api/v1/clans/tag-info", ctx -> {
            JsonObject o = CommunityController.body(ctx.body());
            Set<String> uuids = new LinkedHashSet<>();
            JsonElement arr = o.get("uuids");
            if (arr != null && arr.isJsonArray()) {
                for (JsonElement e : arr.getAsJsonArray()) {
                    if (uuids.size() >= 200) break;
                    if (e.isJsonPrimitive()) uuids.add(CommunityController.uuid(e.getAsString()));
                }
            }
            ctx.json(ApiResponse.ok(ClanRepository.tagInfo(uuids)));
        });

        app.post("/api/v1/clans/color", ctx -> {
            JsonObject o = CommunityController.body(ctx.body());
            String uuid = CommunityController.uuid(str(o, "uuid"));
            int color = o.has("color") && o.get("color").isJsonPrimitive() ? o.get("color").getAsInt() : -1;
            reply(ctx, ClanRepository.setColor(uuid, color), Map.of());
        });

        app.post("/api/v1/clans/style", ctx -> {
            JsonObject o = CommunityController.body(ctx.body());
            String uuid = CommunityController.uuid(str(o, "uuid"));
            reply(ctx, ClanRepository.setStyle(uuid, str(o, "style")), Map.of());
        });

        app.post("/api/v1/clans/emblem", ctx -> {
            JsonObject o = CommunityController.body(ctx.body());
            String uuid = CommunityController.uuid(str(o, "uuid"));
            reply(ctx, ClanRepository.setEmblem(uuid, str(o, "emblem")), Map.of());
        });

        app.post("/api/v1/clans/challenge", ctx -> {
            JsonObject o = CommunityController.body(ctx.body());
            String uuid = CommunityController.uuid(str(o, "uuid"));
            int size = o.has("teamSize") && o.get("teamSize").isJsonPrimitive() ? o.get("teamSize").getAsInt() : 5;
            reply(ctx, com.pwp.core.db.ClanChallenges.create(uuid, str(o, "tag"), size, now()), Map.of());
        });

        app.post("/api/v1/clans/challenge/answer", ctx -> {
            JsonObject o = CommunityController.body(ctx.body());
            String uuid = CommunityController.uuid(str(o, "uuid"));
            long id = o.has("id") && o.get("id").isJsonPrimitive() ? o.get("id").getAsLong() : 0;
            boolean accept = o.has("accept") && o.get("accept").isJsonPrimitive() && o.get("accept").getAsBoolean();
            com.pwp.core.db.ClanChallenges.Answered a = com.pwp.core.db.ClanChallenges.answer(uuid, id, accept, now());
            reply(ctx, a.deny(), Map.of("tournamentId", a.tournamentId()));
        });

        app.post("/api/v1/clans/challenge/start", ctx -> {
            JsonObject o = CommunityController.body(ctx.body());
            String uuid = CommunityController.uuid(str(o, "uuid"));
            long id = o.has("id") && o.get("id").isJsonPrimitive() ? o.get("id").getAsLong() : 0;
            reply(ctx, com.pwp.core.db.ClanChallenges.start(uuid, id, now()), Map.of());
        });

        // бот Discord: связать/отвязать канал, каналы, сообщение из канала, лента
        app.post("/api/v1/clans/discord/link", ctx -> {
            JsonObject o = CommunityController.body(ctx.body());
            String did = discordId(str(o, "discordId")), gid = discordId(str(o, "guildId")), cid = discordId(str(o, "channelId"));
            com.pwp.core.db.ClanDiscord.Linked l = com.pwp.core.db.ClanDiscord.link(did, gid, cid, now());
            reply(ctx, l.deny(), Map.of("tag", l.tag()));
        });

        app.post("/api/v1/clans/discord/unlink", ctx -> {
            JsonObject o = CommunityController.body(ctx.body());
            boolean admin = o.has("admin") && o.get("admin").isJsonPrimitive() && o.get("admin").getAsBoolean();
            reply(ctx, com.pwp.core.db.ClanDiscord.unlink(discordId(str(o, "discordId")), discordId(str(o, "channelId")), admin), Map.of());
        });

        app.get("/api/v1/clans/discord/channels", ctx -> ctx.json(ApiResponse.ok(com.pwp.core.db.ClanDiscord.channels())));

        app.post("/api/v1/clans/discord/message", ctx -> {
            JsonObject o = CommunityController.body(ctx.body());
            reply(ctx, com.pwp.core.db.ClanDiscord.fromDiscord(
                    discordId(str(o, "discordId")), discordId(str(o, "channelId")), str(o, "text"), now()), Map.of());
        });

        app.get("/api/v1/clans/discord/feed", ctx -> {
            // боту: новые строки чата из игры (без пришедших из Discord) и журнал кланов со связанными каналами
            long afterChat = Params.longOr(ctx.queryParam("afterChat"), -1);
            long afterHist = Params.longOr(ctx.queryParam("afterHistory"), -1);
            Map<String, Object> m = new LinkedHashMap<>();
            if (afterChat < 0 || afterHist < 0) {
                m.put("lastChat", ClanRepository.lastChatId());
                m.put("lastHistory", ClanRepository.lastHistoryId());
                m.put("chat", List.of());
                m.put("history", List.of());
                ctx.json(ApiResponse.ok(m));
                return;
            }
            com.pwp.api.social.SocialConfig cfg = com.pwp.core.db.SocialConfigStore.get();
            List<Long> clans = new ArrayList<>();
            for (Map<String, Object> ch : com.pwp.core.db.ClanDiscord.channels()) clans.add((Long) ch.get("clanId"));
            List<ClanRepository.Chat> msgs = cfg.on(com.pwp.api.social.SocialConfig.DISCORD_BRIDGE)
                    ? ClanRepository.chatFeed(clans, afterChat)
                    : List.of();
            List<Map<String, Object>> chat = new ArrayList<>();
            // из Discord — не возвращать туда же; системные строки бот берёт из журнала (history)
            for (ClanRepository.Chat c : msgs)
                if (!"ds".equals(c.source()) && !"sys".equals(c.source())) chat.addAll(chatJson(List.of(c)));
            List<Map<String, Object>> hist = cfg.on(com.pwp.api.social.SocialConfig.DISCORD_FEED)
                    ? ClanRepository.historyFeed(afterHist, 100)
                    : List.of();
            List<Map<String, Object>> histLinked = new ArrayList<>();
            // модерация и внутренние дела офицеров (муты, настройки) в канал клана не уходят
            for (Map<String, Object> h : hist)
                if (clans.contains((Long) h.get("clanId")) && !ClanRepository.discordHidden((String) h.get("kind")))
                    histLinked.add(h);
            m.put("lastChat", msgs.isEmpty() ? Math.max(afterChat, ClanRepository.lastChatId()) : msgs.get(msgs.size() - 1).id());
            m.put("lastHistory", hist.isEmpty() ? afterHist : (Long) hist.get(hist.size() - 1).get("id"));
            m.put("chat", chat);
            m.put("history", histLinked);
            ctx.json(ApiResponse.ok(m));
        });

        app.get("/api/v1/clans/card/{tag}", ctx -> {
            // боту: карточка клана для /clan (уровень, рейтинг, бойцы и кто в сети)
            String tag = ClanRules.normalizeTag(ctx.pathParam("tag"));
            Map<String, Object> m = tag == null ? null : ClanRepository.publicPage(tag, now());
            if (m == null) {
                ctx.json(ApiResponse.error("no_clan"));
                return;
            }
            Object id = m.remove("internalId");
            int online = 0;
            if (id instanceof Long l) {
                long t = now();
                for (ClanRepository.Member mem : ClanRepository.members(l)) {
                    if (com.pwp.core.social.Presence.of(mem.uuid(), t) != null) online++;
                }
            }
            m.put("online", online);
            m.remove("history");
            ctx.json(ApiResponse.ok(m));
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
            long id = Params.longOr(ctx.pathParam("id"), 0);
            boolean approve = o.has("approve") && o.get("approve").isJsonPrimitive() && o.get("approve").getAsBoolean();
            String deny = ClanRepository.decideRename(id, approve, CommunityController.clip(str(o, "by"), 32), now());
            String leader = deny == null ? ClanRepository.leaderOf(id) : null;
            reply(ctx, deny, leader == null ? Map.of() : Map.of("leader", leader));
        });

        // управление кланами модерацией (docs/CLAN_ROLES_PLAN.md §3): уровень — роль сессии веб-модерации или
        // поле level от игрового сервера (он сам проверил права игрока); право — ClanAdminRules
        app.get("/api/v1/admin/clans/search", ctx -> ctx.json(ApiResponse.ok(ClanAdminRepository.search(query(ctx)))));

        app.get("/api/v1/admin/clans/card/{id}", ctx -> {
            Map<String, Object> card = ClanAdminRepository.card(Params.longOr(ctx.pathParam("id"), 0), now());
            ctx.json(card == null ? ApiResponse.error("no_clan") : ApiResponse.ok(card));
        });

        app.post("/api/v1/admin/clans/action", ctx -> {
            JsonObject o = CommunityController.body(ctx.body());
            ClanAdminRules.Level level = adminLevel(ctx, o);
            ClanAdminRules.Op op = ClanAdminRules.Op.of(str(o, "op"));
            if (op == null) throw new BadRequestResponse("bad op");
            String target = str(o, "target");
            if (!target.isEmpty()) target = CommunityController.uuid(target);
            if (op == ClanAdminRules.Op.RESTORE && target.isEmpty() && !str(o, "leaderName").isEmpty()) {
                Player p = PlayerRepository.findByNickname(str(o, "leaderName"));
                target = p == null ? "" : p.uuid;
            }
            int minutes = o.has("minutes") && o.get("minutes").isJsonPrimitive() ? o.get("minutes").getAsInt() : 0;
            boolean on = o.has("on") && o.get("on").isJsonPrimitive() && o.get("on").getAsBoolean();
            ClanAdminRepository.Request r = new ClanAdminRepository.Request(
                    op, target, str(o, "role"), minutes, str(o, "tag"), str(o, "name"), on, str(o, "reason"));
            long id = o.has("id") && o.get("id").isJsonPrimitive() ? o.get("id").getAsLong() : 0;
            String by = CommunityController.clip(str(o, "by"), 32);
            Object admin = ctx.attribute("adminUuid");
            if (by.isEmpty() && admin != null) by = admin.toString();
            reply(ctx, ClanAdminRepository.apply(level, id, r, by, now()), Map.of("target", target));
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
            if (c.uuid() != null && !c.uuid().isEmpty()) m.put("uuid", c.uuid());
            m.put("name", c.name());
            m.put("text", c.text());
            m.put("at", c.createdAt());
            if (c.source() != null && !c.source().isEmpty()) m.put("source", c.source());
            out.add(m);
        }
        return out;
    }

    /** id Discord (снежинка): только цифры, иначе 400. */
    private static String discordId(String s) {
        if (s == null || !s.matches("\\d{5,25}")) throw new BadRequestResponse("bad discord id");
        return s;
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


    private static long now() {
        return System.currentTimeMillis();
    }

    /**
     * Где соклановцы сейчас — как у друзей ({@code SocialController}): {@code status} LOBBY/MATCH/OFFLINE, в матче —
     * карта и режим. Видят только члены того же клана (это ответ {@code /clans/me}).
     */
    @SuppressWarnings("unchecked")
    static void withPresence(Map<String, Object> me, long now) {
        if (me == null || !(me.get("clan") instanceof Map<?, ?> clan)) return;
        if (!(clan.get("members") instanceof List<?> members)) return;
        for (Object o : members) {
            if (!(o instanceof Map<?, ?> raw)) continue;
            Map<String, Object> m = (Map<String, Object>) raw;
            com.pwp.core.social.Presence.Where w = com.pwp.core.social.Presence.of(String.valueOf(m.get("uuid")), now);
            m.put("status", w == null ? "OFFLINE" : w.lobby() ? "LOBBY" : "MATCH");
            if (w != null && !w.lobby()) {
                m.put("map", w.map());
                m.put("mode", w.mode());
            }
        }
    }
}
