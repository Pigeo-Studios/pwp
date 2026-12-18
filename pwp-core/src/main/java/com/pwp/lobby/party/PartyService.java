package com.pwp.lobby.party;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.pwp.api.bot.Bots;
import com.pwp.api.core.CoreApi;
import com.pwp.api.lobby.MatchHandoff;
import com.pwp.api.social.PartyBook;
import com.pwp.api.social.PartyBook.Party;
import com.pwp.api.social.PartyJson;
import com.pwp.api.time.GameClock;
import com.pwp.api.util.ServerThread;
import com.pwp.coreclient.network.data.DataRequests;
import com.pwp.coreserver.community.ReportService;
import com.pwp.lobby.ServerManager;
import com.pwp.lobby.match.MatchAllocator;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.server.ServerLifecycleHooks;

/**
 * Пати на лобби ({@code docs/SOCIAL_PLAN.md} §1). Источник правды — core (волна 3Б: пати есть и в лаунчере, и на
 * сайте): книга {@link PartyBook} здесь — зеркало из опроса {@code /api/v1/party/state} (раз в 2 с и сразу после
 * действия), действия уходят в {@code /api/v1/party/action}. Core недоступен — зеркало остаётся последним известным:
 * собранные пати не рассыпаются, очередь и переброс в матч работают. Матчи узнают состав из
 * {@link MatchHandoff#PARTIES_FILE}. Состояние для GUI — тип данных {@link #TYPE}, сервер сам шлёт его, когда что-то
 * поменялось.
 *
 * <p>Болванчики пати не получают ({@code Bots.partyAllowed}; тест-флаг «болванчики в пати» вкладки «Боты» пускает
 * их: лобби называет их core «у меня на месте» и само принимает за них приглашение). Ответ на приглашение работает и
 * с матч-сервера (core знает пати и там); остальное — только в лобби.
 */
public final class PartyService {
    /** Тип данных GUI: состояние пати игрока, приглашение, онлайн лобби. */
    public static final String TYPE = "party";

    public static final String K = "pwp_core.party.";

    /** Опрос core: раз в 2 с (тиков лобби). */
    private static final int POLL_TICKS = 40;

    private static final PartyBook BOOK = new PartyBook();
    private static boolean enabled;
    private static int ticks;
    private static int sentRevision = -1;
    private static String sentMatches = "";
    private static boolean pushAll;
    /** Зеркало «Ищу пати» из core (uuid в нижнем регистре). */
    private static final java.util.Set<String> LFG = java.util.concurrent.ConcurrentHashMap.newKeySet();

    private static boolean polling;
    private static boolean pollSoon;
    /** Приглашения, о которых уже сказали (кому → от кого и куда). */
    private static final java.util.Map<String, String> TOLD = new java.util.HashMap<>();

    private PartyService() {}

    /** Из {@code LobbyMod} на лобби-сервере. */
    public static void enable() {
        enabled = true;
        com.pwp.coreserver.chat.ChatLines.partyChat = PartyService::chat;
    }

    /**
     * Строка в канал «Пати» ({@code ChatChannel.PARTY}): участникам пати, которые в лобби. Фильтр и мут —
     * {@code ChatGuard}; кто кого заблокировал, тот того не читает ({@code FriendService.blockedEither}).
     */
    public static void chat(ServerPlayer p, String raw) {
        if (Bots.isBot(p)) return;
        Party party = enabled ? BOOK.partyOf(p.getStringUUID()) : null;
        if (party == null) {
            com.pwp.api.util.PlayerFeedback.deny(p, K + "deny.no_party");
            return;
        }
        String text = com.pwp.coreserver.community.ChatGuard.filter(p, raw);
        if (text == null || text.isBlank()) return;
        for (String id : lobbyMembers(party.id)) {
            ServerPlayer m = online(id);
            if (m == null) continue;
            if (m != p && com.pwp.coreserver.social.FriendService.blockedEither(p.getUUID(), m.getUUID())) continue;
            com.pwp.coreserver.chat.ChatLines.send(m, com.pwp.api.chat.ChatChannel.PARTY, p, text);
        }
    }

    public static boolean enabled() {
        return enabled;
    }

    /** Зеркало книги core (только чтение: очередь, голос пати, команды). */
    public static PartyBook book() {
        return BOOK;
    }

    private static long now() {
        return GameClock.serverTicks();
    }

    // ───────────────────────────── вход/выход/тик ─────────────────────────────

    public static void onJoin(ServerPlayer p) {
        if (!enabled || !Bots.partyAllowed(p)) return;
        pushAll = true; // онлайн лобби у всех поменялся
        pollSoon = true; // core узнает, что он здесь, а он — свою пати
    }

    public static void onLeave(ServerPlayer p) {
        if (!enabled || !Bots.partyAllowed(p)) return;
        pushAll = true;
        pollSoon = true;
    }

    /** Раз в тик лобби. */
    public static void tick() {
        if (!enabled) return;
        ticks++;
        if (pollSoon || ticks % POLL_TICKS == 0) poll(null);
        String matches = matchesKey();
        boolean revisionChanged = BOOK.revision() != sentRevision;
        if (revisionChanged || !matches.equals(sentMatches)) {
            sentRevision = BOOK.revision();
            sentMatches = matches;
            writeMatchFiles();
        }
        if (revisionChanged || pushAll) {
            pushAll = false;
            pushToLobby();
        }
    }

    /**
     * Опрос core: кто у лобби на месте (болванчики под флагом тоже) и ревизия зеркала; пришёл снимок — зеркало
     * заменяется. Сбой — зеркало как было. {@code then} — на главном потоке после ответа (успех или нет).
     */
    private static void poll(Runnable then) {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (!enabled || server == null || !CoreApi.isConfigured()) {
            // матч-сервер зеркала не держит и «у меня на месте» core не называет (там это матч, не лобби)
            if (then != null) then.run();
            return;
        }
        if (polling && then == null) return;
        polling = true;
        pollSoon = false;
        List<String> present = new ArrayList<>();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (Bots.partyAllowed(p)) present.add(p.getStringUUID());
        }
        java.util.concurrent.CompletableFuture<JsonObject> req = CoreApi.partyState(present, BOOK.revision());
        // future упал (сбой цепочки): thenOnServer колбэк не зовёт — флаг снять и then выполнить здесь,
        // на главном потоке, иначе опрос залипал до перезапуска лобби
        req.whenComplete((r, err) -> {
            if (err != null) {
                server.execute(() -> {
                    polling = false;
                    if (then != null) then.run();
                });
            }
        });
        ServerThread.thenOnServer(req, server, resp -> {
            polling = false;
            JsonObject d = CoreApi.isSuccess(resp) ? CoreApi.dataObject(resp) : null;
            PartyBook.Snapshot snap = d == null ? null : PartyJson.read(d);
            if (d != null) readLfg(d);
            if (snap != null) {
                BOOK.load(snap, now());
                tellNewInvites(server);
            }
            if (then != null) then.run();
        });
    }

    /** Кто включил «Ищу пати» — приходит в каждом ответе core (ревизию книги не двигает). */
    private static void readLfg(JsonObject d) {
        java.util.Set<String> now = new java.util.HashSet<>();
        if (d.has("lfg") && d.get("lfg").isJsonArray()) {
            for (com.google.gson.JsonElement e : d.getAsJsonArray("lfg")) {
                if (e.isJsonPrimitive()) now.add(e.getAsString().toLowerCase(java.util.Locale.ROOT));
            }
        }
        if (!now.equals(LFG)) {
            LFG.clear();
            LFG.addAll(now);
            pushAll = true;
        }
    }

    /** Новое приглашение игроку в лобби: тост и строка (с других серверов скажет лента друзей). */
    private static void tellNewInvites(MinecraftServer server) {
        long now = now();
        java.util.Map<String, String> live = new java.util.HashMap<>();
        for (ServerPlayer p : List.copyOf(server.getPlayerList().getPlayers())) {
            PartyBook.Invite inv = BOOK.inviteOf(p.getStringUUID(), now);
            if (inv == null) continue;
            String key = inv.partyId() + ":" + inv.inviterName();
            live.put(p.getStringUUID(), key);
            if (key.equals(TOLD.get(p.getStringUUID()))) continue;
            if (Bots.isBot(p)) {
                // тест «болванчики в пати» (вкладка «Боты»): болванчик принимает приглашение сам
                answer(p, true);
                continue;
            }
            ReportService.notice(p, Component.translatable(K + "toast.invited", inv.inviterName()), "info");
            p.sendSystemMessage(Component.translatable(K + "chat.invited", inv.inviterName())
                    .withStyle(ChatFormatting.YELLOW));
        }
        TOLD.clear();
        TOLD.putAll(live);
    }

    private static String matchesKey() {
        StringBuilder b = new StringBuilder();
        for (MatchAllocator.MatchInfo mi : MatchAllocator.getActiveMatches().values()) {
            if (mi.phase == MatchAllocator.MatchPhase.ENDING) continue;
            b.append(mi.serverId).append(',');
        }
        return b.toString();
    }

    /** Состав пати — в папки всех живых матчей (новые матчи получают его на ближайшем тике). */
    private static void writeMatchFiles() {
        List<MatchHandoff.PartyEntry> entries = new ArrayList<>();
        for (Party p : BOOK.parties()) entries.add(new MatchHandoff.PartyEntry(p.id, p.leader, p.memberIds()));
        String json = MatchHandoff.partiesToJson(entries).toString();
        for (MatchAllocator.MatchInfo mi : MatchAllocator.getActiveMatches().values()) {
            if (mi.phase == MatchAllocator.MatchPhase.ENDING) continue;
            ServerManager.writeHandoffFile(mi.serverId, MatchHandoff.PARTIES_FILE, json);
        }
    }

    private static void pushToLobby() {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) return;
        for (ServerPlayer p : List.copyOf(server.getPlayerList().getPlayers())) {
            if (!Bots.isBot(p)) DataRequests.send(p, TYPE, stateJson(p));
        }
    }

    // ───────────────────────────── состояние для GUI ─────────────────────────────

    /** JSON типа {@link #TYPE} для игрока. */
    public static String stateJson(ServerPlayer viewer) {
        JsonObject o = new JsonObject();
        o.addProperty("lobby", enabled);
        if (!enabled) return o.toString();
        String me = viewer.getStringUUID();
        o.addProperty("lfg", LFG.contains(me.toLowerCase(java.util.Locale.ROOT)));
        long now = now();
        Party party = BOOK.partyOf(me);
        if (party != null) {
            JsonObject po = new JsonObject();
            po.addProperty("code", party.code);
            po.addProperty("leader", me.equals(party.leader));
            po.addProperty("max", BOOK.maxSize());
            JsonArray ms = new JsonArray();
            for (PartyBook.Member m : party.members()) {
                JsonObject mo = new JsonObject();
                mo.addProperty("id", m.id);
                mo.addProperty("name", m.name);
                mo.addProperty("presence", m.presence.name());
                mo.addProperty("leader", m.id.equals(party.leader));
                mo.addProperty("me", m.id.equals(me));
                ms.add(mo);
            }
            po.add("members", ms);
            int pos = MatchAllocator.queuePositionOf(queueKey(party.id));
            if (pos > 0) po.addProperty("queue", pos);
            o.add("party", po);
        }
        PartyBook.Invite inv = BOOK.inviteOf(me, now);
        if (inv != null) {
            JsonObject io = new JsonObject();
            io.addProperty("from", inv.inviterName());
            io.addProperty("seconds", inv.secondsLeft(now));
            Party ip = BOOK.party(inv.partyId());
            io.addProperty("size", ip == null ? 0 : ip.size());
            o.add("invite", io);
        }
        JsonArray online = new JsonArray();
        MinecraftServer server = viewer.server;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (p == viewer || !Bots.partyAllowed(p)) continue;
            if (party != null && party.has(p.getStringUUID())) continue;
            JsonObject po = new JsonObject();
            po.addProperty("name", p.getGameProfile().getName());
            po.addProperty("inParty", BOOK.partyOf(p.getStringUUID()) != null);
            online.add(po);
            if (online.size() >= 100) break;
        }
        o.add("online", online);
        return o.toString();
    }

    // ───────────────────────────── действия ─────────────────────────────

    /** Итог действия игроку: отказ — причина, успех — подтверждение (ключи lang). */
    private static void reply(ServerPlayer p, String deny, String okKey, Object... args) {
        if (deny != null) {
            ReportService.notice(p, Component.translatable(deny).withStyle(ChatFormatting.RED), "error");
        } else if (okKey != null) {
            ReportService.notice(p, Component.translatable(okKey, args), "success");
        }
        pushAll = true;
    }

    private static boolean guard(ServerPlayer p) {
        if (enabled && Bots.partyAllowed(p)) return true;
        ReportService.notice(p, Component.translatable(K + "deny.not_lobby").withStyle(ChatFormatting.RED), "error");
        return false;
    }

    /**
     * Действие — в core; ответ — игроку, потом свежий снимок и {@code onOk} (строки участникам по новому составу).
     * Core недоступен — отказ с причиной, зеркало не трогаем.
     */
    private static void act(
            ServerPlayer p, String action, JsonObject extra, String okKey, Object[] args, Runnable onOk) {
        if (!CoreApi.isConfigured()) {
            reply(p, K + "deny.core_down", null);
            return;
        }
        ServerThread.thenForPlayer(
                CoreApi.partyAction(p.getStringUUID(), p.getGameProfile().getName(), action, extra),
                p,
                (online, resp) -> {
                    String deny = resp == null
                            ? K + "deny.core_down"
                            : CoreApi.isSuccess(resp) ? null : PartyBook.DENY + error(resp);
                    reply(online, deny, okKey, args);
                    if (deny == null) poll(onOk);
                });
    }

    private static String error(JsonObject resp) {
        String e = resp.has("error") && resp.get("error").isJsonPrimitive()
                ? resp.get("error").getAsString()
                : "";
        return e.matches("[a-z_]{1,32}") ? e : "core_down";
    }

    private static JsonObject obj(String... kv) {
        JsonObject o = new JsonObject();
        for (int i = 0; i + 1 < kv.length; i += 2) o.addProperty(kv[i], kv[i + 1]);
        return o;
    }

    private static final Object[] NO_ARGS = new Object[0];

    /** «Ищу пати» (волна 3Б, M) — в core; флаг виден друзьям в «Сообществе», на сайте, в лаунчере и в Discord. */
    public static void lfg(ServerPlayer p, boolean on) {
        if (!guard(p)) return;
        JsonObject extra = new JsonObject();
        extra.addProperty("on", on);
        act(p, "lfg", extra, on ? K + "ok.lfg_on" : K + "ok.lfg_off", NO_ARGS, null);
    }

    public static void create(ServerPlayer p) {
        if (!guard(p)) return;
        act(p, "create", obj(), K + "ok.created", NO_ARGS, null);
    }

    public static void invite(ServerPlayer p, String targetName) {
        if (!guard(p)) return;
        ServerPlayer target = p.server.getPlayerList().getPlayerByName(targetName);
        JsonObject extra = obj("name", targetName);
        if (target != null) {
            // на этом лобби: uuid как есть (болванчик в базе не живёт), флаг «болванчик без тест-флага»
            extra.addProperty("target", target.getStringUUID());
            extra.addProperty("name", target.getGameProfile().getName());
            extra.addProperty("bot", !Bots.partyAllowed(target));
        }
        // блок друзей, «не в сети», полная пати — решает core (тот же PartyBook и блок-лист друзей)
        act(p, "invite", extra, K + "ok.invited", new Object[] {targetName}, null);
    }

    /** Ответ на приглашение — и с матч-сервера: пати живёт в core. */
    public static void answer(ServerPlayer p, boolean accept) {
        if (Bots.isBot(p) && !Bots.partyAllowed(p)) return;
        JsonObject extra = new JsonObject();
        extra.addProperty("accept", accept);
        String name = p.getGameProfile().getName();
        act(
                p,
                "answer",
                extra,
                accept ? K + "ok.joined" : null,
                NO_ARGS,
                accept ? () -> tellParty(p.getStringUUID(), K + "chat.member_joined", name) : null);
    }

    public static void joinByCode(ServerPlayer p, String code) {
        if (!guard(p)) return;
        String name = p.getGameProfile().getName();
        act(
                p,
                "join",
                obj("code", code == null ? "" : code),
                K + "ok.joined",
                NO_ARGS,
                () -> tellParty(p.getStringUUID(), K + "chat.member_joined", name));
    }

    public static void leave(ServerPlayer p) {
        if (!guard(p)) return;
        Party party = BOOK.partyOf(p.getStringUUID());
        List<String> ids = party == null ? List.of() : party.memberIds();
        String name = p.getGameProfile().getName();
        act(
                p,
                "leave",
                obj(),
                K + "ok.left",
                NO_ARGS,
                () -> tellIds(ids, p.getStringUUID(), K + "chat.member_left", name));
    }

    public static void kick(ServerPlayer p, String targetId) {
        if (!guard(p)) return;
        Party party = BOOK.partyOf(p.getStringUUID());
        PartyBook.Member m = party == null ? null : party.member(targetId);
        act(
                p,
                "kick",
                obj("target", targetId == null ? "" : targetId),
                K + "ok.kicked",
                new Object[] {m == null ? "?" : m.name},
                () -> {
                    ServerPlayer t = online(targetId);
                    if (t != null) ReportService.notice(t, Component.translatable(K + "toast.kicked"), "info");
                });
    }

    public static void promote(ServerPlayer p, String targetId) {
        if (!guard(p)) return;
        Party party = BOOK.partyOf(p.getStringUUID());
        PartyBook.Member m = party == null ? null : party.member(targetId);
        String name = m == null ? "?" : m.name;
        act(
                p,
                "promote",
                obj("target", targetId == null ? "" : targetId),
                null,
                NO_ARGS,
                () -> tellParty(p.getStringUUID(), K + "chat.new_leader", name));
    }

    public static void newCode(ServerPlayer p) {
        if (!guard(p)) return;
        act(p, "code", obj(), K + "ok.new_code", NO_ARGS, null);
    }

    public static void disband(ServerPlayer p) {
        if (!guard(p)) return;
        Party party = BOOK.partyOf(p.getStringUUID());
        List<String> ids = party == null ? List.of() : party.memberIds();
        act(p, "disband", obj(), K + "ok.disbanded", NO_ARGS, () -> {
            for (String id : ids) {
                ServerPlayer t = online(id);
                if (t != null && !id.equals(p.getStringUUID()))
                    ReportService.notice(t, Component.translatable(K + "toast.disbanded"), "info");
            }
        });
    }

    /** «По одному»: запись пати в очереди матча распадается на одиночные с теми же местами. */
    public static void split(ServerPlayer p) {
        if (!guard(p)) return;
        Party party = BOOK.partyOf(p.getStringUUID());
        if (party == null) {
            reply(p, PartyBook.DENY + "no_party", null);
            return;
        }
        if (!p.getStringUUID().equals(party.leader)) {
            reply(p, PartyBook.DENY + "not_leader", null);
            return;
        }
        boolean ok = MatchAllocator.splitQueued(queueKey(party.id), lobbyMembers(party.id));
        reply(p, ok ? null : K + "deny.not_queued", K + "ok.split");
    }

    // ───────────────────────────── для очереди матча ─────────────────────────────

    public static String queueKey(int partyId) {
        return "party:" + partyId;
    }

    /** id пати из ключа очереди; не пати — -1. */
    public static int partyIdOf(String queueKey) {
        if (queueKey == null || !queueKey.startsWith("party:")) return -1;
        try {
            return Integer.parseInt(queueKey.substring(6));
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** Участники пати, которые сейчас в лобби (uuid), лидер первым. */
    public static List<String> lobbyMembers(int partyId) {
        Party party = BOOK.party(partyId);
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        List<String> out = new ArrayList<>();
        if (party == null || server == null) return out;
        if (server.getPlayerList().getPlayer(UUID.fromString(party.leader)) != null) out.add(party.leader);
        for (String id : party.memberIds()) {
            if (id.equals(party.leader)) continue;
            if (server.getPlayerList().getPlayer(UUID.fromString(id)) != null) out.add(id);
        }
        return out;
    }

    /**
     * Кого вести в матч вместе с игроком: лидер пати ведёт всех участников в лобби; не лидер (или без пати) идёт
     * один. Первый элемент — сам игрок. Вне лобби — только он.
     */
    public static List<ServerPlayer> groupFor(ServerPlayer p) {
        List<ServerPlayer> out = new ArrayList<>();
        out.add(p);
        if (!enabled) return out;
        Party party = BOOK.partyOf(p.getStringUUID());
        if (party == null || !p.getStringUUID().equals(party.leader)) return out;
        for (String id : lobbyMembers(party.id)) {
            if (id.equals(p.getStringUUID())) continue;
            ServerPlayer m = online(id);
            if (m != null) out.add(m);
        }
        return out;
    }

    /** id пати игрока (-1 — нет). */
    public static int partyIdFor(ServerPlayer p) {
        Party party = enabled ? BOOK.partyOf(p.getStringUUID()) : null;
        return party == null ? -1 : party.id;
    }

    /** Игрок — лидер своей пати (без пати — false). */
    public static boolean leads(ServerPlayer p) {
        Party party = enabled ? BOOK.partyOf(p.getStringUUID()) : null;
        return party != null && p.getStringUUID().equals(party.leader);
    }

    // ───────────────────────────── внутреннее ─────────────────────────────

    private static ServerPlayer online(String id) {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) return null;
        try {
            return server.getPlayerList().getPlayer(UUID.fromString(id));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static void tellParty(String about, String key, Object... args) {
        Party party = BOOK.partyOf(about);
        if (party != null) tellIds(party.memberIds(), null, key, args);
    }

    /** Строка участникам на этом сервере ({@code except} — кроме него). */
    private static void tellIds(List<String> ids, String except, String key, Object... args) {
        Component line = Component.translatable(key, args).withStyle(ChatFormatting.AQUA);
        for (String id : ids) {
            if (id.equals(except)) continue;
            ServerPlayer t = online(id);
            if (t != null) t.sendSystemMessage(line);
        }
    }
}
