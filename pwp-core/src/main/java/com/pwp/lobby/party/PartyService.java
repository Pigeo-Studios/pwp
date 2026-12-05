package com.pwp.lobby.party;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.pwp.api.bot.Bots;
import com.pwp.api.lobby.MatchHandoff;
import com.pwp.api.social.PartyBook;
import com.pwp.api.social.PartyBook.Party;
import com.pwp.api.social.PartyBook.Presence;
import com.pwp.api.time.GameClock;
import com.pwp.coreclient.network.data.DataRequests;
import com.pwp.coreserver.community.ReportService;
import com.pwp.lobby.ServerManager;
import com.pwp.lobby.match.MatchAllocator;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.server.ServerLifecycleHooks;

/**
 * Пати на лобби ({@code docs/SOCIAL_PLAN.md} §1). Книга — {@link PartyBook} в памяти лобби; матчи узнают состав из
 * {@link MatchHandoff#PARTIES_FILE}, лобби узнаёт «кто в матче» из {@link MatchHandoff#ONLINE_FILE}. Состояние для
 * GUI — тип данных {@link #TYPE}, сервер сам шлёт его, когда что-то поменялось.
 *
 * <p>Болванчики пати не получают ({@code Bots.partyAllowed}; тест-флаг «болванчики в пати» вкладки «Боты» пускает
 * их и сам принимает за них приглашение). На матч-сервере сервис выключен — пакеты пати
 * получают отказ «только в лобби».
 */
public final class PartyService {
    /** Тип данных GUI: состояние пати игрока, приглашение, онлайн лобби. */
    public static final String TYPE = "party";

    public static final String K = "pwp_core.party.";

    /** Файл онлайна матча старше — не верим (матч завис или выключен). */
    private static final long ONLINE_MAX_AGE_MS = 30_000;

    private static final PartyBook BOOK = new PartyBook();
    private static boolean enabled;
    private static int ticks;
    private static int sentRevision = -1;
    private static String sentMatches = "";
    private static boolean pushAll;

    private PartyService() {}

    /** Из {@code LobbyMod} на лобби-сервере. */
    public static void enable() {
        enabled = true;
    }

    public static boolean enabled() {
        return enabled;
    }

    public static PartyBook book() {
        return BOOK;
    }

    private static long now() {
        return GameClock.serverTicks();
    }

    // ───────────────────────────── вход/выход/тик ─────────────────────────────

    public static void onJoin(ServerPlayer p) {
        if (!enabled || !Bots.partyAllowed(p)) return;
        BOOK.rename(p.getStringUUID(), p.getGameProfile().getName());
        BOOK.presence(p.getStringUUID(), Presence.LOBBY, now());
        pushAll = true; // онлайн лобби у всех поменялся
    }

    public static void onLeave(ServerPlayer p) {
        if (!enabled || !Bots.partyAllowed(p)) return;
        // ушёл с лобби: в матч (файл онлайна матча вернёт MATCH в течение 5 с) или из игры
        BOOK.presence(p.getStringUUID(), Presence.OFFLINE, now());
        pushAll = true;
    }

    /** Раз в тик лобби. */
    private static int limitsVersion = -1;

    public static void tick() {
        if (!enabled) return;
        ticks++;
        int cfgVersion = com.pwp.coreserver.social.SocialSettings.version();
        if (cfgVersion != limitsVersion) {
            // лимиты пати — из настроек сообщества админа (docs/SOCIAL_PLAN.md §6.6)
            limitsVersion = cfgVersion;
            com.pwp.api.social.SocialConfig c = com.pwp.coreserver.social.SocialSettings.get();
            BOOK.limits(
                    c.get(com.pwp.api.social.SocialConfig.PARTY_MAX),
                    c.get(com.pwp.api.social.SocialConfig.PARTY_INVITE_SEC) * 20L,
                    c.get(com.pwp.api.social.SocialConfig.PARTY_OFFLINE_MIN) * 1200L);
        }
        if (ticks % 100 == 0) refreshPresence();
        if (ticks % 20 == 0) BOOK.tick(now());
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

    /** Кто из пати в матче: по файлам онлайна живых матчей; остальные не в лобби — «не в сети». */
    private static void refreshPresence() {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) return;
        Set<String> inMatch = new HashSet<>();
        for (MatchAllocator.MatchInfo mi : MatchAllocator.getActiveMatches().values()) {
            inMatch.addAll(ServerManager.readOnline(mi.serverId, ONLINE_MAX_AGE_MS));
        }
        long now = now();
        for (Party party : BOOK.parties()) {
            for (PartyBook.Member m : party.members()) {
                if (server.getPlayerList().getPlayer(UUID.fromString(m.id)) != null) {
                    BOOK.presence(m.id, Presence.LOBBY, now);
                } else if (inMatch.contains(m.id)) {
                    BOOK.presence(m.id, Presence.MATCH, now);
                } else {
                    BOOK.presence(m.id, Presence.OFFLINE, now);
                }
            }
        }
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

    public static void create(ServerPlayer p) {
        if (!guard(p)) return;
        reply(p, BOOK.create(p.getStringUUID(), p.getGameProfile().getName()), K + "ok.created");
    }

    public static void invite(ServerPlayer p, String targetName) {
        if (!guard(p)) return;
        ServerPlayer target = p.server.getPlayerList().getPlayerByName(targetName);
        if (target != null && com.pwp.coreserver.social.FriendService.blockedEither(p.getUUID(), target.getUUID())) {
            // блок-лист друзей: ни приглашений, ни заявок (docs/SOCIAL_PLAN.md §6.2)
            reply(p, K + "deny.blocked", K + "ok.invited", targetName);
            return;
        }
        String deny = BOOK.invite(
                p.getStringUUID(),
                p.getGameProfile().getName(),
                target == null ? "?" + targetName : target.getStringUUID(),
                target != null,
                target != null && !Bots.partyAllowed(target),
                now());
        reply(p, deny, K + "ok.invited", targetName);
        if (deny == null && target != null && Bots.isBot(target)) {
            // тест «болванчики в пати» (вкладка «Боты»): болванчик принимает приглашение сам
            answer(target, true);
            return;
        }
        if (deny == null && target != null) {
            ReportService.notice(
                    target,
                    Component.translatable(
                            K + "toast.invited", p.getGameProfile().getName()),
                    "info");
            target.sendSystemMessage(Component.translatable(
                            K + "chat.invited", p.getGameProfile().getName())
                    .withStyle(ChatFormatting.YELLOW));
        }
    }

    public static void answer(ServerPlayer p, boolean accept) {
        if (!guard(p)) return;
        if (!accept) {
            BOOK.decline(p.getStringUUID());
            reply(p, null, null);
            return;
        }
        String deny = BOOK.accept(p.getStringUUID(), p.getGameProfile().getName(), now());
        reply(p, deny, K + "ok.joined");
        if (deny == null)
            tellParty(p, K + "chat.member_joined", p.getGameProfile().getName());
    }

    public static void joinByCode(ServerPlayer p, String code) {
        if (!guard(p)) return;
        String deny = BOOK.joinByCode(p.getStringUUID(), p.getGameProfile().getName(), code);
        reply(p, deny, K + "ok.joined");
        if (deny == null)
            tellParty(p, K + "chat.member_joined", p.getGameProfile().getName());
    }

    public static void leave(ServerPlayer p) {
        if (!guard(p)) return;
        Party party = BOOK.partyOf(p.getStringUUID());
        String deny = BOOK.leave(p.getStringUUID());
        reply(p, deny, K + "ok.left");
        if (deny == null && party != null)
            tellMembers(party, K + "chat.member_left", p.getGameProfile().getName());
    }

    public static void kick(ServerPlayer p, String targetId) {
        if (!guard(p)) return;
        Party party = BOOK.partyOf(p.getStringUUID());
        PartyBook.Member m = party == null ? null : party.member(targetId);
        String deny = BOOK.kick(p.getStringUUID(), targetId);
        reply(p, deny, K + "ok.kicked", m == null ? "?" : m.name);
        if (deny == null && m != null) {
            ServerPlayer t = online(targetId);
            if (t != null) ReportService.notice(t, Component.translatable(K + "toast.kicked"), "info");
        }
    }

    public static void promote(ServerPlayer p, String targetId) {
        if (!guard(p)) return;
        Party party = BOOK.partyOf(p.getStringUUID());
        PartyBook.Member m = party == null ? null : party.member(targetId);
        String deny = BOOK.promote(p.getStringUUID(), targetId);
        reply(p, deny, null);
        if (deny == null && party != null && m != null) tellMembers(party, K + "chat.new_leader", m.name);
    }

    public static void newCode(ServerPlayer p) {
        if (!guard(p)) return;
        reply(p, BOOK.newCode(p.getStringUUID()), K + "ok.new_code");
    }

    public static void disband(ServerPlayer p) {
        if (!guard(p)) return;
        Party party = BOOK.partyOf(p.getStringUUID());
        List<String> ids = party == null ? List.of() : party.memberIds();
        String deny = BOOK.disband(p.getStringUUID());
        reply(p, deny, K + "ok.disbanded");
        if (deny == null) {
            for (String id : ids) {
                ServerPlayer t = online(id);
                if (t != null && t != p) ReportService.notice(t, Component.translatable(K + "toast.disbanded"), "info");
            }
        }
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

    private static void tellParty(ServerPlayer about, String key, Object... args) {
        Party party = BOOK.partyOf(about.getStringUUID());
        if (party != null) tellMembers(party, key, args);
    }

    private static void tellMembers(Party party, String key, Object... args) {
        Component line = Component.translatable(key, args).withStyle(ChatFormatting.AQUA);
        for (String id : party.memberIds()) {
            ServerPlayer t = online(id);
            if (t != null) t.sendSystemMessage(line);
        }
    }
}
