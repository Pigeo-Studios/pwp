package com.pwp.coreserver.social;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.pwp.api.bot.Bots;
import com.pwp.api.core.CoreApi;
import com.pwp.api.lobby.MatchServerName;
import com.pwp.api.social.SocialConfig;
import com.pwp.api.time.GameClock;
import com.pwp.api.util.ServerThread;
import com.pwp.coreclient.network.data.DataRequests;
import com.pwp.coreserver.community.ChatGuard;
import com.pwp.coreserver.community.ReportService;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

/**
 * Друзья на игровом сервере ({@code docs/SOCIAL_PLAN.md} §6.2). Хранит core ({@code FriendRepository}, правила —
 * {@code FriendRules}); здесь — действия из экрана «Друзья», личные сообщения (фильтр и мут — {@link ChatGuard}),
 * опрос ленты core раз в {@link #FEED_MS} (ЛС и тосты «друг в сети», «заявка», «принял») и кэш связей онлайна:
 * кто кому друг (бонус «вместе» в матче) и кто кого заблокировал (приглашения в пати). «К другу» — только в лобби:
 * сервер сам берёт у core, где друг, и ведёт в тот же матч. Болванчики друзей не имеют ({@code Bots.isBot}).
 */
public final class FriendService {
    public static final String TYPE = "friends";
    public static final String CHAT_TYPE = "friendChat";
    private static final long FEED_MS = 3_000L;
    private static final Pattern CODE = Pattern.compile("[a-z_]{1,32}");
    private static final Set<String> ACTIONS = Set.of("request", "answer", "cancel", "remove", "block", "unblock");

    /** Друзья онлайн-игрока (uuid строчными). */
    private static final Map<UUID, Set<String>> FRIENDS = new ConcurrentHashMap<>();
    /** Кого игрок заблокировал (uuid строчными). */
    private static final Map<UUID, Set<String>> BLOCKED = new ConcurrentHashMap<>();
    /** ЛС получателю на этом сервере: показ ответом на отправку или лентой — что раньше, второе не дублирует. */
    private static final com.pwp.api.chat.EchoDedupe SENT = new com.pwp.api.chat.EchoDedupe();

    private static long nextFeed;
    private static long feedUntil;
    /** Последние id ЛС и событий; -1 — узнать заново (никого онлайн или старт). */
    private static long lastDm = -1;

    private static long lastEvent = -1;

    // ───────────────────────────── связи онлайна ─────────────────────────────

    public static boolean areFriends(UUID a, UUID b) {
        Set<String> f = FRIENDS.get(a);
        return f != null && f.contains(key(b));
    }

    /** {@code who} заблокировал {@code target}. */
    public static boolean blocks(UUID who, UUID target) {
        Set<String> b = BLOCKED.get(who);
        return b != null && b.contains(key(target));
    }

    public static boolean blockedEither(UUID a, UUID b) {
        return blocks(a, b) || blocks(b, a);
    }

    private static String key(UUID u) {
        return u.toString().toLowerCase(Locale.ROOT);
    }

    @SubscribeEvent
    public void onLogin(PlayerEvent.PlayerLoggedInEvent e) {
        if (e.getEntity() instanceof ServerPlayer p && !Bots.isBot(p)) reloadRelations(p.server, List.of(p.getUUID()));
    }

    @SubscribeEvent
    public void onLogout(PlayerEvent.PlayerLoggedOutEvent e) {
        FRIENDS.remove(e.getEntity().getUUID());
        BLOCKED.remove(e.getEntity().getUUID());
    }

    /** Перечитать друзей и блок-лист игроков (из core одним запросом). */
    public static void reloadRelations(MinecraftServer server, List<UUID> who) {
        if (!CoreApi.isConfigured() || who.isEmpty()) return;
        List<String> ids = new ArrayList<>();
        for (UUID u : who) ids.add(key(u));
        ServerThread.thenOnServer(CoreApi.socialRelations(ids), server, resp -> {
            JsonObject d = CoreApi.isSuccess(resp) ? CoreApi.dataObject(resp) : null;
            if (d == null) return;
            JsonObject fr = d.has("friends") && d.get("friends").isJsonObject() ? d.getAsJsonObject("friends") : null;
            JsonObject bl = d.has("blocked") && d.get("blocked").isJsonObject() ? d.getAsJsonObject("blocked") : null;
            for (UUID u : who) {
                if (server.getPlayerList().getPlayer(u) == null) continue;
                FRIENDS.put(u, set(fr, key(u)));
                BLOCKED.put(u, set(bl, key(u)));
            }
        });
    }

    private static Set<String> set(JsonObject o, String k) {
        Set<String> out = ConcurrentHashMap.newKeySet();
        if (o != null && o.has(k) && o.get(k).isJsonArray()) {
            for (JsonElement e : o.getAsJsonArray(k)) out.add(e.getAsString().toLowerCase(Locale.ROOT));
        }
        return out;
    }

    // ───────────────────────────── данные для экрана ─────────────────────────────

    /** Тип {@link #TYPE}: друзья со статусом, заявки, блок-лист, недавние соратники. */
    public static CompletableFuture<JsonObject> fetchState(ServerPlayer p) {
        if (Bots.isBot(p) || !CoreApi.isConfigured()) return DataRequests.empty();
        return CoreApi.friends(p.getStringUUID());
    }

    public static String stateJson(ServerPlayer p, JsonObject resp) {
        JsonObject d = CoreApi.isSuccess(resp) ? CoreApi.dataObject(resp) : null;
        if (d == null) return "{\"error\":true}";
        Set<String> fr = ConcurrentHashMap.newKeySet();
        if (d.has("friends") && d.get("friends").isJsonArray()) {
            for (JsonElement e : d.getAsJsonArray("friends")) {
                fr.add(str(e.getAsJsonObject(), "uuid").toLowerCase(Locale.ROOT));
            }
        }
        FRIENDS.put(p.getUUID(), fr);
        // «к другу в матч» — только из лобби (из матча матч не сменить)
        d.addProperty("canJoin", !com.pwp.api.ServerRole.isMatchServer());
        return d.toString();
    }

    /** Тип {@link #CHAT_TYPE}: переписка с другом ({@code other} — uuid), последние 50. */
    public static CompletableFuture<JsonObject> fetchChat(ServerPlayer p, String other) {
        if (Bots.isBot(p) || !CoreApi.isConfigured() || !isUuid(other)) return DataRequests.empty();
        return CoreApi.directHistory(p.getStringUUID(), other).thenApply(resp -> {
            JsonObject o = new JsonObject();
            o.addProperty("other", other.toLowerCase(Locale.ROOT));
            JsonElement msgs = CoreApi.isSuccess(resp) ? resp.get("data") : null;
            o.add("messages", msgs != null && msgs.isJsonArray() ? msgs : new JsonArray());
            if (!CoreApi.isSuccess(resp)) o.addProperty("error", true);
            return o;
        });
    }

    // ───────────────────────────── действия ─────────────────────────────

    /** Действие из экрана: тело — поля действия, {@code uuid} и {@code name} ставятся здесь. */
    public static void action(ServerPlayer p, String action, JsonObject body) {
        if (!ACTIONS.contains(action) || Bots.isBot(p)) return;
        if (!CoreApi.isConfigured()) {
            deny(p, "offline");
            return;
        }
        body.addProperty("uuid", p.getStringUUID());
        body.addProperty("name", p.getGameProfile().getName());
        ServerThread.thenForPlayer(CoreApi.friendAction(action, body), p, (online, resp) -> {
            if (resp == null) {
                deny(online, "offline");
                return;
            }
            if (!CoreApi.isSuccess(resp)) {
                deny(online, error(resp));
                return;
            }
            JsonObject d = CoreApi.dataObject(resp);
            String ok = action;
            if (action.equals("request")
                    && d != null
                    && d.has("accepted")
                    && d.get("accepted").getAsBoolean()) ok = "became";
            if (action.equals("answer"))
                ok = body.has("accept") && body.get("accept").getAsBoolean() ? "accepted" : "declined";
            ReportService.notice(
                    online,
                    Component.translatable("pwp_core.friend.ok." + ok).withStyle(ChatFormatting.GREEN),
                    "success");
            // кого ещё задело: перечитать связи и экран, если он здесь (тосты — через ленту core)
            List<UUID> touched = new ArrayList<>();
            touched.add(online.getUUID());
            String other = d != null && d.has("target") ? str(d, "target") : firstUuid(body, "target", "from");
            UUID o = parse(other);
            if (o != null && online.server.getPlayerList().getPlayer(o) != null) touched.add(o);
            reloadRelations(online.server, touched);
            for (UUID u : touched) {
                ServerPlayer t = online.server.getPlayerList().getPlayer(u);
                if (t != null) DataRequests.refresh(t, TYPE);
            }
        });
    }

    /** Личное сообщение другу ({@code to} — uuid; {@code toName} — ник для строки отправителю). */
    public static void dm(ServerPlayer p, String to, String toName, String raw) {
        if (Bots.isBot(p) || !isUuid(to)) return;
        if (!CoreApi.isConfigured()) {
            deny(p, "offline");
            return;
        }
        if (!SocialSettings.get().on(SocialConfig.DIRECT_MESSAGES)) {
            deny(p, "dm_off");
            return;
        }
        String text = ChatGuard.filter(p, raw);
        if (text == null || text.isBlank()) return;
        String name = p.getGameProfile().getName();
        ServerThread.thenForPlayer(CoreApi.directMessage(p.getStringUUID(), name, to, text), p, (online, resp) -> {
            if (!CoreApi.isSuccess(resp)) {
                deny(online, resp == null ? "offline" : error(resp));
                return;
            }
            JsonObject d = CoreApi.dataObject(resp);
            UUID target = parse(to);
            // эхо отправителю: «ЛС → ник» (строка с ником и аватаркой получателя, волна 3)
            com.pwp.coreserver.chat.ChatLines.sendRemote(
                    online,
                    com.pwp.api.chat.ChatChannel.DM_OUT,
                    target,
                    toName,
                    text,
                    target == null ? null : com.pwp.coreserver.social.ClanService.infoOf(target),
                    0);
            ServerPlayer t =
                    target == null ? null : online.server.getPlayerList().getPlayer(target);
            // лента могла принести это ЛС получателю раньше ответа — тогда оно уже показано
            if (t != null
                    && d != null
                    && d.has("id")
                    && d.get("id").isJsonPrimitive()
                    && SENT.claimOwn(d.get("id").getAsLong())) {
                deliverDm(t, online, online.getUUID(), name, text);
            }
            DataRequests.refresh(online, CHAT_TYPE);
        });
    }

    /** «К другу»: из лобби — в матч, где друг (где он, сервер узнаёт у core сам). */
    public static void joinFriend(ServerPlayer p, String friend) {
        if (Bots.isBot(p) || !isUuid(friend)) return;
        if (com.pwp.api.ServerRole.isMatchServer()) {
            deny(p, "join_lobby_only");
            return;
        }
        if (!CoreApi.isConfigured()) {
            deny(p, "offline");
            return;
        }
        String want = friend.toLowerCase(Locale.ROOT);
        ServerThread.thenForPlayer(CoreApi.friends(p.getStringUUID()), p, (online, resp) -> {
            JsonObject d = CoreApi.isSuccess(resp) ? CoreApi.dataObject(resp) : null;
            if (d == null) {
                deny(online, "offline");
                return;
            }
            JsonObject f = null;
            if (d.has("friends") && d.get("friends").isJsonArray()) {
                for (JsonElement e : d.getAsJsonArray("friends")) {
                    if (want.equalsIgnoreCase(str(e.getAsJsonObject(), "uuid"))) f = e.getAsJsonObject();
                }
            }
            if (f == null) {
                deny(online, "not_friends");
                return;
            }
            int matchId = MatchServerName.id(str(f, "server"));
            if (!"MATCH".equals(str(f, "status")) || matchId < 0) {
                deny(online, "friend_not_in_match");
                return;
            }
            com.pwp.api.lobby.LobbyActions lobby = com.pwp.api.lobby.LobbyActions.get();
            if (lobby == null) {
                deny(online, "join_lobby_only");
                return;
            }
            lobby.joinMatchById(matchId, online);
        });
    }

    // ───────────────────────────── лента core ─────────────────────────────

    @SubscribeEvent
    public void onTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !CoreApi.isConfigured()) return;
        long now = GameClock.realMillis();
        if (now < nextFeed || now < feedUntil) return;
        nextFeed = now + FEED_MS;
        MinecraftServer server = event.getServer();
        List<String> online = new ArrayList<>();
        for (ServerPlayer p : List.copyOf(server.getPlayerList().getPlayers())) {
            if (!Bots.isBot(p)) online.add(p.getStringUUID());
        }
        if (online.isEmpty()) {
            // никого: при следующем входе не вываливать старое
            lastDm = -1;
            lastEvent = -1;
            SENT.clear();
            return;
        }
        feedUntil = now + 30_000L;
        long afterDm = lastDm, afterEvent = lastEvent;
        ServerThread.thenOnServer(CoreApi.socialFeed(online, afterDm, afterEvent), server, resp -> {
            feedUntil = 0;
            JsonObject d = CoreApi.isSuccess(resp) ? CoreApi.dataObject(resp) : null;
            if (d == null) return;
            lastDm = d.has("lastDm") ? d.get("lastDm").getAsLong() : lastDm;
            lastEvent = d.has("lastEvent") ? d.get("lastEvent").getAsLong() : lastEvent;
            if (afterDm < 0 || afterEvent < 0) return;
            if (d.has("dms") && d.get("dms").isJsonArray()) {
                for (JsonElement e : d.getAsJsonArray("dms")) {
                    JsonObject m = e.getAsJsonObject();
                    if (!SENT.claimFeed(m.get("id").getAsLong())) continue;
                    ServerPlayer t = player(server, str(m, "to"));
                    if (t != null) {
                        UUID from = parse(str(m, "from"));
                        ServerPlayer fp =
                                from == null ? null : server.getPlayerList().getPlayer(from);
                        deliverDm(
                                t,
                                fp,
                                from,
                                str(m, "fromName"),
                                str(m, "text"),
                                com.pwp.coreclient.chat.ChatNet.sourceFlag(str(m, "source")));
                    }
                }
            }
            if (d.has("events") && d.get("events").isJsonArray()) {
                Set<UUID> reload = new HashSet<>();
                for (JsonElement e : d.getAsJsonArray("events")) event(server, e.getAsJsonObject(), reload);
                if (!reload.isEmpty()) reloadRelations(server, new ArrayList<>(reload));
            }
        });
    }

    private static void event(MinecraftServer server, JsonObject e, Set<UUID> reload) {
        ServerPlayer t = player(server, str(e, "to"));
        if (t == null) return;
        String who = str(e, "actorName");
        if (who.isEmpty()) who = "?";
        switch (str(e, "kind")) {
            case "online" -> ReportService.notice(
                    t,
                    Component.translatable("pwp_core.friend.toast.online", who).withStyle(ChatFormatting.AQUA),
                    "info");
            case "request" -> {
                ReportService.notice(
                        t,
                        Component.translatable("pwp_core.friend.toast.request", who)
                                .withStyle(ChatFormatting.AQUA),
                        "info");
                DataRequests.refresh(t, TYPE);
            }
            case "party_invite" -> {
                // приглашение в пати из core (волна 3Б): лобби говорит само по своему зеркалу, здесь — матч
                if (com.pwp.lobby.party.PartyService.enabled()) return;
                ReportService.notice(t, Component.translatable("pwp_core.party.toast.invited", who), "info");
                t.sendSystemMessage(Component.translatable("pwp_core.party.chat.invited", who)
                        .withStyle(ChatFormatting.YELLOW));
            }
            case "accepted" -> {
                ReportService.notice(
                        t,
                        Component.translatable("pwp_core.friend.toast.accepted", who)
                                .withStyle(ChatFormatting.GREEN),
                        "success");
                reload.add(t.getUUID());
                DataRequests.refresh(t, TYPE);
            }
            default -> {}
        }
    }

    /** Входящее ЛС: автор на этом сервере — со стороной и аватаркой, иначе — по uuid и нику (вне матча). */
    private static void deliverDm(ServerPlayer to, ServerPlayer fromOnline, UUID fromUuid, String from, String text) {
        deliverDm(to, fromOnline, fromUuid, from, text, 0);
    }

    /** {@code flags} — откуда строка ({@code ChatNet.FLAG_SITE}/{@code FLAG_LAUNCHER}, волна 3Б). */
    private static void deliverDm(
            ServerPlayer to, ServerPlayer fromOnline, UUID fromUuid, String from, String text, int flags) {
        if (fromOnline != null && flags == 0)
            com.pwp.coreserver.chat.ChatLines.send(to, com.pwp.api.chat.ChatChannel.DM_IN, fromOnline, text);
        else
            com.pwp.coreserver.chat.ChatLines.sendRemote(
                    to,
                    com.pwp.api.chat.ChatChannel.DM_IN,
                    fromUuid,
                    from,
                    text,
                    fromUuid == null ? null : com.pwp.coreserver.social.ClanService.infoOf(fromUuid),
                    flags);
        ReportService.notice(to, Component.translatable("pwp_core.friend.toast.dm", from), "info");
        DataRequests.refresh(to, CHAT_TYPE);
    }

    // ───────────────────────────── мелочи ─────────────────────────────

    public static void deny(ServerPlayer p, String code) {
        String c = code != null && CODE.matcher(code).matches() ? code : "unknown";
        ReportService.notice(
                p, Component.translatable("pwp_core.friend.deny." + c).withStyle(ChatFormatting.RED), "error");
    }

    private static String error(JsonObject resp) {
        return resp.has("error") && !resp.get("error").isJsonNull()
                ? resp.get("error").getAsString()
                : "";
    }

    private static ServerPlayer player(MinecraftServer server, String uuid) {
        UUID u = parse(uuid);
        if (u == null) return null;
        ServerPlayer p = server.getPlayerList().getPlayer(u);
        return p == null || Bots.isBot(p) ? null : p;
    }

    private static UUID parse(String s) {
        try {
            return s == null || s.isEmpty() ? null : UUID.fromString(s);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    static boolean isUuid(String s) {
        return s != null && s.length() == 36 && parse(s) != null;
    }

    private static String firstUuid(JsonObject o, String... keys) {
        for (String k : keys) {
            String v = str(o, k);
            if (isUuid(v)) return v;
        }
        return "";
    }

    static String str(JsonObject o, String k) {
        JsonElement e = o == null ? null : o.get(k);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : "";
    }
}
