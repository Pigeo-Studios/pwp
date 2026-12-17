package com.pwp.lobby.tournament;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.pwp.api.bot.Bots;
import com.pwp.api.core.CoreApi;
import com.pwp.api.lobby.MatchHandoff;
import com.pwp.api.match.GameModes;
import com.pwp.api.match.ModePatterns;
import com.pwp.api.social.TournamentRoster;
import com.pwp.api.social.TournamentRules;
import com.pwp.api.time.GameClock;
import com.pwp.api.util.ServerThread;
import com.pwp.coreserver.community.ReportService;
import com.pwp.lobby.ServerManager;
import com.pwp.lobby.maps.MapConfig;
import com.pwp.lobby.maps.MapRegistry;
import com.pwp.lobby.match.MatchAllocator;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.server.ServerLifecycleHooks;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Турнирные матчи в лобби ({@code docs/SOCIAL_PLAN.md} §3.4). Раз в {@link #POLL_MS} спрашивает core, какие пары
 * сетки готовы; когда в лобби набралось по {@link TournamentRules#minToStart} бойцов каждой команды
 * ({@link TournamentRules#canLaunch}), берёт матч ({@code claim}: второй раз его не дадут), поднимает отдельный
 * сервер с картой и режимом турнира и файлом составов {@link MatchHandoff#ROSTER_FILE}, а когда тот готов —
 * переносит составы. Обычные игроки в такой матч не попадают ({@code MatchInfo.tournament}); итог шлёт сам матч,
 * упавший до итога — {@code release} (пара снова «готова»). Болванчики составов не имеют.
 */
public final class TournamentLauncher {
    private static final Logger LOG = LoggerFactory.getLogger(TournamentLauncher.class);
    private static final long POLL_MS = 10_000L;
    /** Сколько ждать готовности сервера, прежде чем сдаться и отпустить пару. */
    private static final long BOOT_TIMEOUT_MS = 5 * 60_000L;
    /** Подсказка «ждём свободный сервер/соперников» — не чаще. */
    private static final long HINT_MS = 60_000L;

    /** Поднятый турнирный матч. */
    private record Running(int serverId, TournamentRoster roster, MatchAllocator.MatchInfo info, long launchedAt) {}

    private static final Map<Integer, Running> RUNNING = new ConcurrentHashMap<>();
    /** Пары, которые сейчас берутся/подняты: «tid:idx». */
    private static final Set<String> BUSY = ConcurrentHashMap.newKeySet();

    /** Когда пара последний раз получила подсказку «ждём» («tid:idx»); запись старше {@link #HINT_MS} не нужна. */
    private static final Map<String, Long> HINTED = new ConcurrentHashMap<>();

    private static long nextPoll;
    private static boolean inFlight;

    private TournamentLauncher() {}

    private static String key(long tid, int idx) {
        return tid + ":" + idx;
    }

    public static void tick() {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) return;
        long now = GameClock.realMillis();
        stepRunning(server, now);
        if (inFlight || now < nextPoll || !CoreApi.isConfigured()) return;
        nextPoll = now + POLL_MS;
        inFlight = true;
        java.util.concurrent.CompletableFuture<JsonObject> req = CoreApi.tournamentsPending();
        // future упал: thenOnServer колбэк не зовёт — снять «запрос идёт» на главном потоке, иначе опрос встаёт
        // навсегда
        req.whenComplete((r, err) -> {
            if (err != null) server.execute(() -> inFlight = false);
        });
        ServerThread.thenOnServer(req, server, resp -> {
            inFlight = false;
            JsonArray list = CoreApi.isSuccess(resp) ? CoreApi.dataArray(resp) : null;
            if (list == null) return;
            for (JsonElement e : list) {
                if (e.isJsonObject()) consider(server, e.getAsJsonObject(), GameClock.realMillis());
            }
        });
    }

    /** Пара готова: хватает ли бойцов в лобби и есть ли сервер. */
    private static void consider(MinecraftServer server, JsonObject m, long now) {
        long tid = m.get("tournamentId").getAsLong();
        int idx = m.get("match").getAsInt();
        String k = key(tid, idx);
        if (BUSY.contains(k)) return;
        int teamSize = m.has("teamSize") ? m.get("teamSize").getAsInt() : 2;
        List<ServerPlayer> a = online(server, m.getAsJsonObject("a"));
        List<ServerPlayer> b = online(server, m.getAsJsonObject("b"));
        String title = str(m, "title");
        if (!TournamentRules.canLaunch(a.size(), b.size(), teamSize)) {
            hint(
                    k,
                    now,
                    a,
                    b,
                    Component.translatable(
                            "pwp_core.tournament.wait_players",
                            title,
                            str(m.getAsJsonObject("a"), "name"),
                            str(m.getAsJsonObject("b"), "name"),
                            TournamentRules.minToStart(teamSize)));
            return;
        }
        if (!MatchAllocator.canLaunchExtra()) {
            hint(k, now, a, b, Component.translatable("pwp_core.tournament.wait_server", title));
            return;
        }
        MapConfig map = pickMap(str(m, "map"), mode(str(m, "mode")));
        if (map == null) {
            LOG.warn("Турнир {}: нет карты '{}' для режима {}", tid, str(m, "map"), str(m, "mode"));
            return;
        }
        BUSY.add(k);
        java.util.concurrent.CompletableFuture<JsonObject> claim = CoreApi.tournamentClaim(tid, idx, "lobby");
        // future упал: пару отпустить (на главном потоке, как и успешный ответ), иначе она занята до перезапуска
        claim.whenComplete((r, err) -> {
            if (err != null) server.execute(() -> BUSY.remove(k));
        });
        ServerThread.thenOnServer(claim, server, resp -> {
            JsonObject d = CoreApi.isSuccess(resp) ? CoreApi.dataObject(resp) : null;
            TournamentRoster roster = TournamentRoster.fromClaim(d);
            if (roster == null) {
                BUSY.remove(k); // уже взят другим лобби или сетка поменялась
                return;
            }
            launch(server, roster, map, mode(str(d, "mode")));
        });
    }

    private static void launch(MinecraftServer server, TournamentRoster roster, MapConfig map, String mode) {
        MatchHandoff.Settings s = settings(map, mode);
        ServerManager.StartResult sr = ServerManager.startMatchServer(
                map.name,
                map.maxPlayers,
                map.worldPath,
                dir -> {
                    MatchAllocator.writeSettingsBeforeBoot(dir, map, s);
                    try {
                        Files.writeString(
                                dir.resolve(MatchHandoff.ROSTER_FILE),
                                roster.toJson().toString(),
                                StandardCharsets.UTF_8);
                    } catch (java.io.IOException e) {
                        LOG.error("Турнир {}: файл составов не записан", roster.tournamentId(), e);
                    }
                },
                false);
        if (sr.error != null) {
            LOG.error("Турнир {} матч {}: сервер не запущен: {}", roster.tournamentId(), roster.match(), sr.error);
            release(roster);
            return;
        }
        MatchAllocator.MatchInfo mi = new MatchAllocator.MatchInfo();
        mi.serverId = sr.serverId;
        mi.port = sr.port;
        mi.mapName = map.name;
        mi.displayName = map.displayName;
        mi.mode = s.mode();
        mi.modeDisplayName = GameModes.orAas(s.mode()).displayName();
        mi.maxPlayers = GameModes.playerCap(s.mode(), map.maxPlayers);
        mi.blueFaction = s.blueFaction();
        mi.redFaction = s.redFaction();
        mi.blueTickets = s.blueTickets();
        mi.redTickets = s.redTickets();
        mi.worldPath = map.worldPath;
        mi.startedAt = GameClock.realMillis();
        mi.phase = MatchAllocator.MatchPhase.STARTING;
        mi.tournament = true;
        MatchAllocator.addExternal(mi);
        RUNNING.put(sr.serverId, new Running(sr.serverId, roster, mi, GameClock.realMillis()));
        LOG.info(
                "Турнир {} матч {}: {} — {} на {} (сервер {})",
                roster.tournamentId(),
                roster.match(),
                roster.blue().name(),
                roster.red().name(),
                map.name,
                sr.serverId);
        Component line = Component.translatable(
                        "pwp_core.tournament.launching",
                        roster.title(),
                        roster.blue().name(),
                        roster.red().name())
                .withStyle(ChatFormatting.GOLD);
        for (ServerPlayer p : rosterOnline(server, roster)) ReportService.notice(p, line, "info");
    }

    /** Поднятые матчи: готов — перенести составы, завис — отпустить пару. */
    private static void stepRunning(MinecraftServer server, long now) {
        for (Running r : new ArrayList<>(RUNNING.values())) {
            MatchAllocator.MatchInfo mi = r.info();
            if (mi.phase != MatchAllocator.MatchPhase.STARTING) continue;
            MatchHandoff.Status st = ServerManager.readStatus(r.serverId());
            boolean ready = ServerManager.isBooted(r.serverId()) && (st == null || st.settingsApplied());
            if (ready) {
                mi.phase = MatchAllocator.MatchPhase.PLAYING;
                mi.startedAt = now;
                for (ServerPlayer p : rosterOnline(server, r.roster())) MatchAllocator.connectTo(p, mi);
            } else if (now - r.launchedAt() > BOOT_TIMEOUT_MS) {
                LOG.warn(
                        "Турнир {} матч {}: сервер не поднялся — пара отпущена",
                        r.roster().tournamentId(),
                        r.roster().match());
                MatchAllocator.matchEnded(r.serverId());
            }
        }
    }

    /** Игрок жмёт «В бой» (экран «Турниры») или кнопку матча в лобби: перенести, если он в составе. */
    public static void join(ServerPlayer p, int serverId) {
        Running r = RUNNING.get(serverId);
        if (r == null || r.roster().teamOf(p.getStringUUID()) == null) {
            deny(p, "not_roster");
            return;
        }
        if (r.info().phase != MatchAllocator.MatchPhase.PLAYING) {
            deny(p, "starting");
            return;
        }
        MatchAllocator.connectTo(p, r.info());
    }

    /** «В бой» по турниру: найти поднятый матч, где игрок в составе. */
    public static void play(ServerPlayer p, long tournamentId) {
        for (Running r : RUNNING.values()) {
            if (r.roster().tournamentId() == tournamentId && r.roster().teamOf(p.getStringUUID()) != null) {
                join(p, r.serverId());
                return;
            }
        }
        deny(p, "no_live_match");
    }

    /** Сервер матча закрыт (итог отправлен или упал): отметку «идёт» снять — пара вернётся, если итога нет. */
    public static void onMatchEnded(int serverId) {
        Running r = RUNNING.remove(serverId);
        if (r == null) return;
        HINTED.remove(key(r.roster().tournamentId(), r.roster().match()));
        release(r.roster());
    }

    private static void release(TournamentRoster roster) {
        BUSY.remove(key(roster.tournamentId(), roster.match()));
        if (CoreApi.isConfigured()) {
            CoreApi.tournamentRelease(roster.tournamentId(), roster.match()).exceptionally(e -> {
                LOG.warn("Турнир {}: release матча {} не дошёл", roster.tournamentId(), roster.match(), e);
                return null;
            });
        }
    }

    // ───────────────────────────── служебное ─────────────────────────────

    private static MatchHandoff.Settings settings(MapConfig map, String mode) {
        String blue = map.teams.BLUE.faction;
        String red = map.teams.RED.faction;
        List<String> patternNames = new ArrayList<>();
        if (map.capturePointPatterns != null) for (var p : map.capturePointPatterns) patternNames.add(p.name);
        Map<String, String> modePatterns = new HashMap<>();
        if (map.modes != null) {
            map.modes.forEach((id, cfg) -> {
                if (cfg != null && cfg.pattern != null) modePatterns.put(id, cfg.pattern);
            });
        }
        int pattern = ModePatterns.choose(mode, patternNames, modePatterns, new Random());
        return new MatchHandoff.Settings(
                blue,
                red,
                mode,
                GameModes.ticketsFor(mode, map.teams.BLUE.tickets),
                GameModes.ticketsFor(mode, map.teams.RED.tickets),
                true,
                pattern);
    }

    private static String mode(String id) {
        GameModes.Mode m = GameModes.byId(id);
        return m == null ? "micro" : m.id();
    }

    /** Карта турнира; не задана или нет — первая, где объявлен режим, иначе первая голосуемая. */
    private static MapConfig pickMap(String name, String mode) {
        if (name != null && !name.isBlank()) {
            MapConfig m = MapRegistry.get(name);
            if (m != null) return m;
        }
        for (MapConfig m : MapRegistry.getVotable()) if (m.modes != null && m.modes.containsKey(mode)) return m;
        List<MapConfig> all = MapRegistry.getVotable();
        return all.isEmpty() ? null : all.get(0);
    }

    private static List<ServerPlayer> online(MinecraftServer server, JsonObject team) {
        List<ServerPlayer> out = new ArrayList<>();
        if (team == null || !team.has("players")) return out;
        Set<UUID> seen = new HashSet<>();
        for (JsonElement e : team.getAsJsonArray("players")) {
            if (!e.isJsonObject()) continue;
            try {
                UUID id = UUID.fromString(e.getAsJsonObject().get("uuid").getAsString());
                ServerPlayer p = server.getPlayerList().getPlayer(id);
                if (p != null && !Bots.isBot(p) && seen.add(id)) out.add(p);
            } catch (IllegalArgumentException | NullPointerException ex) {
                // core вернул не uuid — такого игрока в лобби нет
            }
        }
        return out;
    }

    private static List<ServerPlayer> rosterOnline(MinecraftServer server, TournamentRoster r) {
        List<ServerPlayer> out = new ArrayList<>();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (!Bots.isBot(p) && r.teamOf(p.getStringUUID()) != null) out.add(p);
        }
        return out;
    }

    private static void hint(String k, long now, List<ServerPlayer> a, List<ServerPlayer> b, Component text) {
        // устаревшие отметки (пара сыграна, турнир снят) — как отсутствующие: чистим, чтобы не копились
        HINTED.values().removeIf(t -> now - t >= HINT_MS);
        Long last = HINTED.get(k);
        if (last != null && now - last < HINT_MS) return;
        HINTED.put(k, now);
        for (ServerPlayer p : a) p.displayClientMessage(text.copy().withStyle(ChatFormatting.GOLD), true);
        for (ServerPlayer p : b) p.displayClientMessage(text.copy().withStyle(ChatFormatting.GOLD), true);
    }

    private static void deny(ServerPlayer p, String code) {
        ReportService.notice(
                p, Component.translatable("pwp_core.tournament.deny." + code).withStyle(ChatFormatting.RED), "error");
    }

    private static String str(JsonObject o, String k) {
        if (o == null) return "";
        JsonElement e = o.get(k);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : "";
    }

    /** Для отладки и экрана судьи: сколько турнирных матчей поднято. */
    public static int running() {
        return RUNNING.size();
    }
}
