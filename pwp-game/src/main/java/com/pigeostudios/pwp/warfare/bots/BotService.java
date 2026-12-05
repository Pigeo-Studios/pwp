package com.pigeostudios.pwp.warfare.bots;

import com.google.gson.JsonObject;
import com.mojang.authlib.GameProfile;
import com.pigeostudios.pwp.warfare.network.PacketHandler;
import com.pigeostudios.pwp.warfare.staging.StagingService;
import com.pigeostudios.pwp.warfare.stats.MatchStatsTracker;
import com.pigeostudios.pwp.warfare.util.Teams;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.api.bot.BotConnection;
import com.pwp.api.bot.Bots;
import com.pwp.api.lobby.LobbyActions;
import com.pwp.api.time.GameClock;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber.Bus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Болванчики — тестовые игроки лобби и матч-сервера ({@link Bots}): добавить, убрать, настроить. Всё в памяти и на
 * главном потоке; после остановки сервера не остаётся ничего, кроме заявки «вернуться в лобби» ({@link BotTravel}).
 * Приказы — {@link BotOrders}, «суета» — {@link BotChaos}. Права и аудит — у вызывающих (пакеты, команда).
 */
@EventBusSubscriber(modid = "pwpwarfare", bus = Bus.FORGE)
public final class BotService {
    private static final Logger LOG = LoggerFactory.getLogger(BotService.class);
    /** Появление по одному-два за тик: десятки входов разом — заметный фриз. */
    private static final int SPAWNS_PER_TICK = 2;

    private static final String E = "pwpwarfare.bots.error.";
    public static final String ERR_NO_MAP = E + "no_map";
    public static final String ERR_FULL = E + "full";
    public static final String ERR_NONE = E + "none";

    /** Настройки болванчиков: задачи у синих и красных свои; {@code follow} — за кем идти в режиме FOLLOW. */
    public record Settings(
            BotBehavior blue,
            BotBehavior red,
            boolean squads,
            boolean respawn,
            boolean slots,
            boolean chaos,
            boolean look,
            BotFire fire,
            boolean saveStats,
            boolean partyBots,
            UUID follow) {
        static final Settings DEFAULT = new Settings(
                BotBehavior.STAY, BotBehavior.STAY, true, true, true, false, true, BotFire.OFF, true, false, null);

        /** Задача команды {@code "BLUE"}/{@code "RED"}. */
        BotBehavior behavior(String team) {
            return "RED".equals(team) ? red : blue;
        }

        public Settings withTasks(BotBehavior newBlue, BotBehavior newRed) {
            return new Settings(
                    newBlue, newRed, squads, respawn, slots, chaos, look, fire, saveStats, partyBots, follow);
        }

        public Settings withSlots(boolean on) {
            return new Settings(blue, red, squads, respawn, on, chaos, look, fire, saveStats, partyBots, follow);
        }

        public Settings withChaos(boolean on) {
            return new Settings(blue, red, squads, respawn, slots, on, look, fire, saveStats, partyBots, follow);
        }

        public Settings withLook(boolean on) {
            return new Settings(blue, red, squads, respawn, slots, chaos, on, fire, saveStats, partyBots, follow);
        }

        public Settings withFire(BotFire mode) {
            return new Settings(blue, red, squads, respawn, slots, chaos, look, mode, saveStats, partyBots, follow);
        }

        public Settings withSaveStats(boolean on) {
            return new Settings(blue, red, squads, respawn, slots, chaos, look, fire, on, partyBots, follow);
        }

        public Settings withPartyBots(boolean on) {
            return new Settings(blue, red, squads, respawn, slots, chaos, look, fire, saveStats, on, follow);
        }

        Settings withFollow(UUID leader) {
            return new Settings(blue, red, squads, respawn, slots, chaos, look, fire, saveStats, partyBots, leader);
        }
    }

    /** {@code name} — прежнее имя бота, пришедшего с другого сервера (null — любое свободное). */
    private record Pending(String team, boolean fromLobby, String name) {}

    private static Settings settings = Settings.DEFAULT;
    static final Map<UUID, BotBrain> BRAINS = new HashMap<>();
    private static final Deque<Pending> QUEUE = new ArrayDeque<>();
    private static int nextIndex;
    private static int evict;

    private BotService() {}

    public static Settings settings() {
        return settings;
    }

    static boolean isLobby() {
        return LobbyActions.get() != null;
    }

    static List<ServerPlayer> bots(MinecraftServer server) {
        List<ServerPlayer> out = new ArrayList<>();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (Bots.isBot(p)) out.add(p);
        }
        return out;
    }

    // ───────────────────────────── добавить и убрать ─────────────────────────────

    /**
     * Поставить в очередь на появление до {@code count} ботов (сколько пустят слоты).
     *
     * @param team BLUE, RED или AUTO (в меньшую); в лобби не используется
     * @return null или ключ ошибки
     */
    public static String add(MinecraftServer server, int count, String team) {
        if (!isLobby()) {
            ServerLevel level = server.overworld();
            if (!StagingService.matchConfigured(level, WarfareWorldData.get(level))) return ERR_NO_MAP;
        }
        return enqueue(server, count, team, false) > 0 ? null : ERR_FULL;
    }

    /** Сколько реально поставлено в очередь. */
    static int enqueue(MinecraftServer server, int count, String team, boolean fromLobby) {
        return enqueue(server, count, team, fromLobby, List.of());
    }

    /** То же с именами: i-й бот заводится с {@code names[i]}, если оно свободно ({@link BotRules#nameFor}). */
    static int enqueue(MinecraftServer server, int count, String team, boolean fromLobby, List<String> names) {
        int bots = bots(server).size() + QUEUE.size();
        int online = server.getPlayerCount() + QUEUE.size();
        int keepFree = settings.slots() ? 0 : BotRules.FREE_SLOTS;
        int n = BotRules.canAdd(count, bots, online, server.getMaxPlayers(), keepFree);
        for (int i = 0; i < n; i++) QUEUE.add(new Pending(team, fromLobby, i < names.size() ? names.get(i) : null));
        return n;
    }

    private static void spawn(MinecraftServer server, Pending pending) {
        List<String> taken = new ArrayList<>();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) taken.add(p.getScoreboardName());
        for (Pending q : QUEUE) if (q.name() != null) taken.add(q.name());
        String name = BotRules.nameFor(pending.name(), taken);
        if (name == null) return;
        ServerPlayer bot = new ServerPlayer(server, server.overworld(), new GameProfile(BotRules.uuidOf(name), name));
        Bots.register(bot.getUUID());
        BRAINS.put(bot.getUUID(), new BotBrain(nextIndex++, pending.team(), pending.fromLobby()));
        Bots.quietly(() -> server.getPlayerList().placeNewPlayer(new BotConnection(), bot));
    }

    /**
     * Убрать ботов (сначала ещё не появившихся, потом последних добавленных).
     *
     * @param count сколько; 0 — всех (и тех, кто «в пути» между лобби и матчем)
     */
    public static String remove(MinecraftServer server, int count) {
        int left = count <= 0 ? Integer.MAX_VALUE : count;
        boolean any = count <= 0 && BotTravel.forget();
        while (left > 0 && !QUEUE.isEmpty()) {
            QUEUE.pollLast();
            left--;
            any = true;
        }
        List<ServerPlayer> bots = bots(server);
        bots.sort((a, b) -> b.getScoreboardName().compareTo(a.getScoreboardName()));
        for (ServerPlayer bot : bots) {
            if (left-- <= 0) break;
            kick(bot);
            any = true;
        }
        return any ? null : ERR_NONE;
    }

    static void kick(ServerPlayer bot) {
        Bots.quietly(() -> bot.connection.disconnect(Component.literal("bot removed")));
    }

    // ───────────────────────────── настройки ─────────────────────────────

    /** Новые настройки от админа ({@code null} — консоль): кто выбрал «за мной», за тем и идут. */
    public static String configure(ServerPlayer admin, Settings next) {
        boolean following = next.blue() == BotBehavior.FOLLOW || next.red() == BotBehavior.FOLLOW;
        UUID follow = !following ? null : admin != null ? admin.getUUID() : settings.follow();
        apply(next.withFollow(follow));
        return null;
    }

    static void apply(Settings next) {
        if (next.blue() != settings.blue() || next.red() != settings.red()) {
            BRAINS.values().forEach(BotBrain::forgetPlace);
        }
        settings = next;
        Bots.setOccupySlots(next.slots());
        Bots.setPartyBots(next.partyBots());
    }

    /** Состояние для вкладки админ-панели. */
    public static JsonObject info(MinecraftServer server) {
        int blue = 0;
        int red = 0;
        List<ServerPlayer> bots = bots(server);
        for (ServerPlayer p : bots) {
            String team = Teams.of(p);
            if (team.equals("BLUE")) blue++;
            else if (team.equals("RED")) red++;
        }
        JsonObject o = new JsonObject();
        o.addProperty("lobby", isLobby());
        o.addProperty("bots", bots.size());
        o.addProperty("blue", blue);
        o.addProperty("red", red);
        o.addProperty("queued", QUEUE.size());
        o.addProperty("online", Bots.slotCount(server));
        o.addProperty("maxPlayers", server.getMaxPlayers());
        o.addProperty("blueTask", settings.blue().id());
        o.addProperty("redTask", settings.red().id());
        o.addProperty("squads", settings.squads());
        o.addProperty("respawn", settings.respawn());
        o.addProperty("slots", settings.slots());
        o.addProperty("chaos", settings.chaos());
        o.addProperty("look", settings.look());
        o.addProperty("fire", settings.fire().id());
        o.addProperty("saveStats", settings.saveStats());
        o.addProperty("partyBots", settings.partyBots());
        return o;
    }

    // ───────────────────────────── события ─────────────────────────────

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        MinecraftServer server = event.getServer();
        boolean lobby = isLobby();
        for (int i = 0; i < SPAWNS_PER_TICK && !QUEUE.isEmpty(); i++) {
            // боты, не занимающие слоты, не лезут в места, освободившиеся для людей, пока стояли в очереди
            if (!settings.slots() && server.getPlayerCount() >= server.getMaxPlayers() - BotRules.FREE_SLOTS) {
                QUEUE.clear();
            } else {
                spawn(server, QUEUE.poll());
            }
        }
        long ticks = GameClock.serverTicks(server);
        BotTravel.tick(server, lobby, ticks);
        if (BRAINS.isEmpty()) return;
        if (evict > 0) {
            remove(server, evict);
            evict = 0;
        }
        // в лобби ходить и думать незачем
        if (!lobby) {
            // копия: бот может уйти или пересоздаться (деплой) во время обхода
            for (ServerPlayer bot : bots(server)) {
                BotBrain brain = BRAINS.get(bot.getUUID());
                if (brain == null) continue;
                try {
                    brain.tick(bot, settings);
                } catch (RuntimeException e) {
                    // тестовый игрок не должен ронять сервер: убрать и показать причину в логе
                    LOG.warn("Болванчик {} убран после ошибки", bot.getScoreboardName(), e);
                    kick(bot);
                }
            }
        }
        if (settings.chaos() && ticks % BotChaos.PERIOD_TICKS == 0) BotChaos.step(server, lobby);
    }

    /** Боты, не занимающие слоты, освобождают место вошедшему человеку (на следующем тике, не внутри входа). */
    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || Bots.isBot(player) || settings.slots()) return;
        MinecraftServer server = player.server;
        evict = BotRules.toEvict(
                server.getPlayerCount(), server.getMaxPlayers(), bots(server).size());
    }

    /** Бот ушёл любым путём (убрали, кикнули из админ-панели): после отряда и тикетов — стереть из команды и табло. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer bot) || !Bots.isBot(bot)) return;
        BRAINS.remove(bot.getUUID());
        Scoreboard scoreboard = bot.server.getScoreboard();
        PlayerTeam team = scoreboard.getPlayersTeam(bot.getScoreboardName());
        if (team != null) scoreboard.removePlayerFromTeam(bot.getScoreboardName(), team);
        MatchStatsTracker.get().forget(bot.getStringUUID());
        if (!isLobby()) {
            WarfareWorldData data = WarfareWorldData.get(bot.serverLevel());
            PacketHandler.sendToAllClients(bot.serverLevel(), data);
        }
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        // матч останавливается: пришедшие из лобби «возвращаются» туда
        if (!isLobby()) {
            List<String> names = new ArrayList<>();
            int back = 0;
            for (Pending p : QUEUE) {
                if (!p.fromLobby()) continue;
                back++;
                if (p.name() != null) names.add(p.name());
            }
            for (ServerPlayer bot : bots(event.getServer())) {
                BotBrain brain = BRAINS.get(bot.getUUID());
                if (brain == null || !brain.fromLobby) continue;
                back++;
                names.add(bot.getScoreboardName());
            }
            BotTravel.sendBack(back, names, settings);
        }
        QUEUE.clear();
        for (ServerPlayer bot : bots(event.getServer())) kick(bot);
        BRAINS.clear();
        BotTravel.reset();
        apply(Settings.DEFAULT);
        evict = 0;
        nextIndex = 0;
    }

    /** Сервер упал с ботами — убрать их имена из отрядов и команд, сохранённых в мире. */
    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        MinecraftServer server = event.getServer();
        BotTravel.onStarted(isLobby());
        WarfareWorldData data = WarfareWorldData.get(server.overworld());
        for (var squad : data.squadRegistry.squads) {
            for (String member : List.copyOf(squad.members)) {
                if (!BotRules.isBotName(member)) continue;
                squad.members.remove(member);
                squad.removeFromFireteams(member);
                data.setDirty();
            }
            if (BotRules.isBotName(squad.leader) && !squad.members.isEmpty()) squad.leader = squad.members.get(0);
        }
        data.squadRegistry.squads.removeIf(s -> s.members.isEmpty());
        Scoreboard scoreboard = server.getScoreboard();
        for (PlayerTeam team : scoreboard.getPlayerTeams()) {
            for (String name : Set.copyOf(team.getPlayers())) {
                if (BotRules.isBotName(name)) scoreboard.removePlayerFromTeam(name, team);
            }
        }
    }
}
