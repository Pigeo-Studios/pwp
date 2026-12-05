package com.pigeostudios.pwp.warfare.social;

import com.google.gson.JsonParser;
import com.pigeostudios.pwp.warfare.match.SquadPick;
import com.pigeostudios.pwp.warfare.match.TeamBalance;
import com.pigeostudios.pwp.warfare.squad.SquadActions;
import com.pigeostudios.pwp.warfare.staging.StagingService;
import com.pigeostudios.pwp.warfare.util.PlayerFeedback;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.api.bot.Bots;
import com.pwp.api.lobby.MatchHandoff;
import com.pwp.api.social.PartyRules;
import com.pwp.api.time.GameClock;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.server.ServerLifecycleHooks;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Пати на матч-сервере ({@code docs/SOCIAL_PLAN.md} §1.5–1.6). Состав приходит от лобби файлом
 * {@link MatchHandoff#PARTIES_FILE}; сюда же матч пишет свой онлайн ({@link MatchHandoff#ONLINE_FILE}), чтобы лобби
 * видело участников «в матче».
 *
 * <ul>
 *   <li>Команда пати переполнена — участник ждёт места и попадает туда сам (баланс {@link TeamBalance} не
 *       трогается: «стак» в обход баланса запрещён, правила 7.1).
 *   <li>Встал в команду без отряда — вступает в отряд пати ({@link PartyRules#squadToFollow}); лидер пати вступил в
 *       отряд — свободные участники его команды подтягиваются. Кто сам вышел из отряда — больше не тянется, пока
 *       не сменит команду.
 * </ul>
 *
 * Работает только в папке {@code match_*} (матч, поднятый лобби).
 */
public final class PartyMatch {
    private static final Logger LOG = LoggerFactory.getLogger(PartyMatch.class);
    private static final Path PARTIES = Path.of(MatchHandoff.PARTIES_FILE);
    private static final Path ONLINE = Path.of(MatchHandoff.ONLINE_FILE);

    /** uuid → пати. */
    private static volatile Map<String, MatchHandoff.PartyEntry> byMember = Map.of();

    private static long partiesModified = -1;
    /** Ждут места в команде пати: uuid → команда. */
    private static final Map<UUID, String> WAITING = new ConcurrentHashMap<>();
    /** Кого пати уже ставила в отряд в этой команде (вышел сам — больше не тянем). */
    private static final Set<UUID> PLACED = ConcurrentHashMap.newKeySet();
    /** Кому уже подсказали команду пати. */
    private static final Set<UUID> HINTED = ConcurrentHashMap.newKeySet();

    private static Boolean enabled;
    private static int ticks;

    private PartyMatch() {}

    public static void register() {
        MinecraftForge.EVENT_BUS.register(PartyMatch.class);
    }

    private static boolean enabled() {
        if (enabled == null) {
            Path dir = Path.of("").toAbsolutePath().getFileName();
            enabled = dir != null && dir.toString().startsWith("match_");
        }
        return enabled;
    }

    // ───────────────────────────── чтение состава ─────────────────────────────

    /** Пати игрока (null — нет). */
    public static MatchHandoff.PartyEntry partyOf(UUID id) {
        return byMember.get(id.toString());
    }

    private static void reloadParties() {
        try {
            if (!Files.isRegularFile(PARTIES)) {
                if (partiesModified != 0) byMember = Map.of();
                partiesModified = 0;
                return;
            }
            long m = Files.getLastModifiedTime(PARTIES).toMillis();
            if (m == partiesModified) return;
            List<MatchHandoff.PartyEntry> list = MatchHandoff.partiesFromJson(
                    JsonParser.parseString(Files.readString(PARTIES, StandardCharsets.UTF_8))
                            .getAsJsonObject());
            Map<String, MatchHandoff.PartyEntry> map = new HashMap<>();
            for (MatchHandoff.PartyEntry e : list) for (String u : e.members()) map.put(u, e);
            byMember = map;
            partiesModified = m;
        } catch (Exception e) {
            // лобби переписывает файл атомарно, но на Windows чтение может попасть на move — прочтём в следующий раз
            com.pwp.api.util.LogOnce.warn(LOG, "party-match-read", "[PartyMatch] cannot read " + PARTIES, e);
        }
    }

    private static void writeOnline(MinecraftServer server) {
        List<String> ids = new ArrayList<>();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (Bots.partyAllowed(p)) ids.add(p.getStringUUID());
        }
        try {
            Path tmp = ONLINE.resolveSibling(ONLINE.getFileName() + ".tmp");
            Files.writeString(
                    tmp, MatchHandoff.onlineToJson(ids, GameClock.realMillis()).toString(), StandardCharsets.UTF_8);
            Files.move(tmp, ONLINE, StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception e) {
            com.pwp.api.util.LogOnce.warn(LOG, "party-match-online", "[PartyMatch] cannot write " + ONLINE, e);
        }
    }

    // ───────────────────────────── команда пати ─────────────────────────────

    private static ServerPlayer online(MinecraftServer server, String id) {
        try {
            return server.getPlayerList().getPlayer(UUID.fromString(id));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** Команда пати игрока на этом сервере (null — пати нет или ещё никто не выбрал). */
    public static String partyTeam(ServerPlayer p) {
        MatchHandoff.PartyEntry party = partyOf(p.getUUID());
        if (party == null) return null;
        ServerPlayer leader = online(p.server, party.leader());
        String leaderTeam = leader == null || leader == p ? null : StagingService.teamOf(leader);
        List<String> teams = new ArrayList<>();
        for (String id : party.members()) {
            if (id.equals(p.getStringUUID()) || id.equals(party.leader())) continue;
            ServerPlayer m = online(p.server, id);
            if (m != null) teams.add(StagingService.teamOf(m));
        }
        return PartyRules.partyTeam(leaderTeam, teams);
    }

    /**
     * Из {@link StagingService#selectTeam}: команда переполнена — если это команда пати, игрок ждёт места. true —
     * ожидание включено (игроку уже сказано).
     */
    public static boolean maybeWait(ServerPlayer p, String target, boolean full) {
        if (!PartyRules.shouldWait(target, partyTeam(p), full)) return false;
        WAITING.put(p.getUUID(), target);
        PlayerFeedback.info(p, "pwpwarfare.party.wait_team");
        return true;
    }

    /** Игрок сам выбрал команду (другую или эту же) — ожидание снимается. */
    public static void clearWait(ServerPlayer p) {
        WAITING.remove(p.getUUID());
    }

    /** Из {@code StagingService.applyTeam}: встал в команду — новая команда, тянем в отряд пати. */
    public static void onTeamJoined(ServerPlayer p) {
        WAITING.remove(p.getUUID());
        PLACED.remove(p.getUUID());
        if (!enabled() || !Bots.partyAllowed(p) || partyOf(p.getUUID()) == null) return;
        followParty(p);
    }

    /** Из {@code SquadActions} после создания отряда/вступления: лидер пати ведёт свободных участников. */
    public static void onSquadChanged(ServerPlayer p) {
        if (!enabled() || !Bots.partyAllowed(p)) return;
        MatchHandoff.PartyEntry party = partyOf(p.getUUID());
        if (party == null || !party.leader().equals(p.getStringUUID())) return;
        String team = StagingService.teamOf(p);
        for (String id : party.members()) {
            if (id.equals(party.leader())) continue;
            ServerPlayer m = online(p.server, id);
            if (m == null || !team.equalsIgnoreCase(StagingService.teamOf(m))) continue;
            followParty(m);
        }
    }

    /** Тест «болванчики в пати»: бот состоит в пати на этом матче — команду и отряд ему даёт пати, не мозг бота. */
    public static boolean botInParty(ServerPlayer bot) {
        return enabled() && Bots.partyBots() && Bots.isBot(bot) && partyOf(bot.getUUID()) != null;
    }

    /** В пати бота есть человек на этом сервере: отряд ведёт он (бот ждёт его отряд, а не собирает свой). */
    public static boolean partyHasHuman(ServerPlayer bot) {
        MatchHandoff.PartyEntry party = partyOf(bot.getUUID());
        if (party == null) return false;
        for (String id : party.members()) {
            ServerPlayer m = online(bot.server, id);
            if (m != null && !Bots.isBot(m)) return true;
        }
        return false;
    }

    /** Бот из пати без отряда: вступить в отряд пати, если он уже есть ({@link #followParty}). */
    public static void botFollow(ServerPlayer bot) {
        if (botInParty(bot)) followParty(bot);
    }

    /** Вступить в отряд пати, если игрок без отряда и сам из него не выходил. */
    private static void followParty(ServerPlayer p) {
        WarfareWorldData data = WarfareWorldData.get(p.serverLevel());
        if (SquadActions.getPlayerSquad(p.getScoreboardName(), data) != null) return;
        if (PLACED.contains(p.getUUID())) return; // уже ставили и он вышел — не тянем
        MatchHandoff.PartyEntry party = partyOf(p.getUUID());
        if (party == null) return;
        String team = StagingService.teamOf(p);
        if (team.isEmpty()) return;
        int leaderSquad = -1;
        Map<Integer, Integer> counts = new HashMap<>();
        Map<Integer, Integer> sizes = new HashMap<>();
        for (WarfareWorldData.Squad s : data.squadRegistry.squads) {
            if (!s.team.equalsIgnoreCase(team)) continue;
            sizes.put(s.id, s.members.size());
            for (String id : party.members()) {
                if (id.equals(p.getStringUUID())) continue;
                ServerPlayer m = online(p.server, id);
                if (m == null || !s.members.contains(m.getScoreboardName())) continue;
                counts.merge(s.id, 1, Integer::sum);
                if (id.equals(party.leader())) leaderSquad = s.id;
            }
        }
        int squad = PartyRules.squadToFollow(
                leaderSquad, counts, id -> sizes.getOrDefault(id, SquadPick.MAX_MEMBERS) >= SquadPick.MAX_MEMBERS);
        if (squad < 0) return;
        PLACED.add(p.getUUID());
        SquadActions.joinInvited(p, squad);
        p.sendSystemMessage(
                Component.translatable("pwpwarfare.party.joined_squad").withStyle(ChatFormatting.AQUA));
    }

    // ───────────────────────────── тик ─────────────────────────────

    @SubscribeEvent
    public static void onTick(TickEvent.ServerTickEvent e) {
        if (e.phase != TickEvent.Phase.END || !enabled()) return;
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) return;
        ticks++;
        if (ticks % 40 == 0) reloadParties();
        if (ticks % 100 == 0) writeOnline(server);
        if (ticks % 20 == 0) {
            tickWaiting(server);
            hintTeams(server);
        }
    }

    /** Ждущих — в команду пати, как только баланс позволит. */
    private static void tickWaiting(MinecraftServer server) {
        for (Map.Entry<UUID, String> w : List.copyOf(WAITING.entrySet())) {
            ServerPlayer p = server.getPlayerList().getPlayer(w.getKey());
            if (p == null || !StagingService.teamOf(p).isEmpty()) {
                WAITING.remove(w.getKey());
                continue;
            }
            int blue = 0, red = 0;
            for (ServerPlayer o : server.getPlayerList().getPlayers()) {
                if (o == p) continue;
                String t = StagingService.teamOf(o);
                if (TeamBalance.BLUE.equalsIgnoreCase(t)) blue++;
                else if (TeamBalance.RED.equalsIgnoreCase(t)) red++;
            }
            if (TeamBalance.canJoin(w.getValue(), blue, red)) {
                WAITING.remove(w.getKey());
                StagingService.selectTeam(p, w.getValue());
            }
        }
    }

    /** Без команды, а пати уже где-то стоит — подсказать (раз за вход). */
    private static void hintTeams(MinecraftServer server) {
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (HINTED.contains(p.getUUID()) || !StagingService.teamOf(p).isEmpty()) continue;
            String team = partyTeam(p);
            if (team == null) continue;
            HINTED.add(p.getUUID());
            p.sendSystemMessage(Component.translatable(
                            "pwpwarfare.party.team_hint",
                            Component.translatable("pwpwarfare.party.team." + team.toLowerCase(java.util.Locale.ROOT)))
                    .withStyle(ChatFormatting.AQUA));
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent e) {
        UUID id = e.getEntity().getUUID();
        WAITING.remove(id);
        PLACED.remove(id);
        HINTED.remove(id);
    }
}
