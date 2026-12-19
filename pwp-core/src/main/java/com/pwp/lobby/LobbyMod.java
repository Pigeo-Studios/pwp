package com.pwp.lobby;

import com.mojang.brigadier.Command;
import com.pwp.api.core.CoreApi;
import com.pwp.api.core.Heartbeat;
import com.pwp.api.core.MatchPolicy;
import com.pwp.api.security.PwpPermissions;
import com.pwp.api.security.StaffPerm;
import com.pwp.api.time.GameClock;
import com.pwp.coreclient.network.LobbyStatePacket;
import com.pwp.coreclient.network.PacketHandler;
import com.pwp.lobby.maps.MapConfig;
import com.pwp.lobby.maps.MapRegistry;
import com.pwp.lobby.match.MatchAllocator;
import com.pwp.lobby.match.MatchAllocator.MatchInfo;
import java.util.*;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.server.ServerLifecycleHooks;

/** Лобби (часть pwp-core). Создаётся только на выделенном сервере вне папки {@code match_*}. */
public class LobbyMod {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(LobbyMod.class);
    private static boolean isMatchServer = false;

    // Mode voting state
    private static boolean modeVoteActive = false;
    private static boolean modeVoteFinished = false;
    private static long modeVoteStartTime = 0;
    private static final int modeVoteDurationSec = com.pwp.api.lobby.VotePhases.MODE_SECONDS;
    private static final Map<UUID, String> modeVotes = new HashMap<>();

    private static String modeVoteWinner = null;
    private static String pendingMapName = null;
    /** Слой цикла (выбран голосованием или админом); null — карта выбрана мимо слоёв (старый форс-старт). */
    private static com.pwp.api.match.layer.Layer pendingLayer = null;

    // Режимы голосования — из реестра GameModes (этап 7 ROADMAP): AAS/Invasion/RAAS + объявленные картой в modes
    // map_config («Микро», «Стрельбище»); «Стычки» в голосовании нет, «Разминку» ставит сидинг (1–5 игроков)
    private static String[] MODE_NAMES = {"aas", "invasion"};
    private static String[] MODE_DISPLAY_NAMES = {"Advance and Secure", "INVASION"};
    private static String[] MODE_DESCRIPTIONS = {
        com.pwp.api.match.GameModes.AAS.description(), com.pwp.api.match.GameModes.INVASION.description()
    };

    /**
     * Объявлены ли «Разминка» и «Плацдарм» там, где их выберет сидинг: у выбранной карты (идёт голосование за режим
     * или стороны), до выбора — хоть у одной карты голосования. Для подсказки «ждём N игроков» на главной лобби
     * (тип {@code lobbySeeding}): [разминка, «Плацдарм»].
     */
    static boolean[] seedingModesDeclared() {
        MapConfig chosen = pendingMapName == null ? null : MapRegistry.get(pendingMapName);
        java.util.List<MapConfig> maps = chosen != null ? java.util.List.of(chosen) : MapRegistry.getVotable();
        boolean warmup = false;
        boolean micro = false;
        for (MapConfig m : maps) {
            var declared = m == null || m.modes == null ? null : m.modes.keySet();
            warmup |= com.pwp.api.match.GameModes.declared(declared, com.pwp.api.match.GameModes.WARMUP)
                    && !com.pwp.api.ServerRole.settings().community().lowOnlineBattle();
            micro |= com.pwp.api.match.GameModes.declared(declared, com.pwp.api.match.GameModes.MICRO);
        }
        return new boolean[] {warmup, micro};
    }

    /** Режимы голосования для карты (вызывается перед голосованием за режим). */
    private static void setModesFor(MapConfig map) {
        var declared = map == null || map.modes == null ? null : map.modes.keySet();
        var modes = com.pwp.api.match.GameModes.votable(declared);
        // сидинг (этап 10b): мало игроков в лобби — только малые режимы, если карта их объявила; 1–5 — разминка
        var server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
        int online = server == null ? 0 : com.pwp.api.bot.Bots.slotCount(server);
        int below = com.pwp.api.ServerRole.settings().community().seedingBelow();
        // «Плацдарм» — до 20 игроков: при большем онлайне его нет в голосовании (Seeding.withinPlayerCap)
        // «бой вместо разминки» (community.lowOnlineBattle) — разминку не ставить, сидинг берёт малый бой
        var seeded = com.pwp.api.ServerRole.settings().community().lowOnlineBattle()
                ? com.pwp.api.match.Seeding.modes(modes, online, below)
                : com.pwp.api.match.Seeding.modes(modes, declared, online, below);
        if (seeded.size() == 1 && seeded.get(0) == com.pwp.api.match.GameModes.WARMUP) {
            broadcastPwp(
                    ChatFormatting.AQUA,
                    "pwp_lobby.msg.seeding_warmup",
                    online,
                    com.pwp.api.match.Seeding.WARMUP_BELOW,
                    com.pwp.api.match.WarmupCountdown.MINUTES);
        } else if (com.pwp.api.match.Seeding.active(online, below)
                && !seeded.equals(com.pwp.api.match.Seeding.withinPlayerCap(modes, online))) {
            broadcastPwp(ChatFormatting.AQUA, "pwp_lobby.msg.seeding", online, below);
        }
        modes = seeded;
        MODE_NAMES = modes.stream().map(com.pwp.api.match.GameModes.Mode::id).toArray(String[]::new);
        MODE_DISPLAY_NAMES = modes.stream()
                .map(com.pwp.api.match.GameModes.Mode::displayName)
                .toArray(String[]::new);
        MODE_DESCRIPTIONS = modes.stream()
                .map(com.pwp.api.match.GameModes.Mode::description)
                .toArray(String[]::new);
    }

    // Результаты последнего завершённого голосования (для экрана итогов)
    private static String resMap = null, resMode = null, resF1 = null, resF2 = null;
    private static int resMapVotes = 0, resModeVotes = 0, resF1Votes = 0, resF2Votes = 0;

    public static void recordResult(String what, String name, int votes) {
        if (name == null) return;
        switch (what) {
            case "MAP" -> {
                resMap = name;
                resMapVotes = votes;
            }
            case "MODE" -> {
                resMode = name;
                resModeVotes = votes;
            }
            case "F1" -> {
                resF1 = name;
                resF1Votes = votes;
            }
            case "F2" -> {
                resF2 = name;
                resF2Votes = votes;
            }
        }
    }

    /** Любое из голосований активно — новые голосования стартовать нельзя. */
    public static boolean isAnyVoteActive() {
        return VotingManager.isActive() || modeVoteActive || FactionVotingManager.isActive();
    }

    public LobbyMod() {
        // Пакеты core-client (переход в матч) вызывают лобби через интерфейс, без рефлексии
        com.pwp.api.lobby.LobbyActions.install(new LobbyActionsImpl());
        FMLJavaModLoadingContext.get().getModEventBus().addListener(this::commonSetup);
        MinecraftForge.EVENT_BUS.register(this);
        // праздник: снежки в лобби по флагу события (docs/HOLIDAY_EVENTS_PLAN.md §5.1)
        MinecraftForge.EVENT_BUS.register(new com.pwp.lobby.holiday.LobbySnowballs());
    }

    private void commonSetup(FMLCommonSetupEvent event) {
        event.enqueueWork(() -> {
            isMatchServer = com.pwp.api.ServerRole.isMatchServer();

            if (isMatchServer) {
                return;
            }

            // папка карт: mapsDir из config/pwp-server.json, пусто — прежний авто-поиск
            String configured = com.pwp.api.ServerRole.settings().mapsDir();
            String[] tryPaths = configured.isBlank()
                    ? new String[] {"../maps", "../PWP-Server/maps", "maps"}
                    : new String[] {configured};
            String foundPath = null;
            for (String p : tryPaths) {
                var f = new java.io.File(p);
                if (f.isDirectory()) {
                    foundPath = p;
                    break;
                }
            }
            if (foundPath == null) {
                foundPath = configured.isBlank() ? "../PWP-Server/maps" : configured;
                log.warn("Папка карт не найдена: {} (mapsDir в config/pwp-server.json)", foundPath);
            }

            MapRegistry.configure(foundPath);
            MapRegistry.loadAll();
            // настройки лобби — секция lobby файла config/pwp-server.json (до 25.11.2026 — config/pwp_lobby.json)
            ServerConfig.load();
            // админ-панель: вкладка «Лобби» видна только на лобби-сервере
            LobbyActionsImpl.registerData();
            // пати (docs/SOCIAL_PLAN.md §1): книга в памяти лобби, состав — файлом в матчи
            com.pwp.lobby.party.PartyService.enable();
            com.pwp.coreclient.network.data.AdminInfo.addFeature(
                    com.pwp.coreclient.network.data.AdminInfo.FEATURE_LOBBY);
        });
    }

    private int heartbeatTicks = 0;
    private int autoVoteTicks = 0;

    /** Авто-голосование не раньше этого момента (пауза после сбоя подготовки / ручной остановки). */
    private static long autoVoteNotBefore = 0;

    private static final long AUTO_VOTE_PAUSE_AFTER_FAIL_MS = 60_000;
    private static final long AUTO_VOTE_PAUSE_AFTER_STOP_MS = 300_000;

    /**
     * Авто-цикл (этап 5): автостарт вкл., лобби свободно, игроков ≥ minPlayers, пауза прошла — начать
     * голосование. Зовётся при входе игрока, конце матча и раз в 5 с (лобби «добрало» игроков — цикл пошёл сам).
     */
    public static void maybeAutoStartVote() {
        boolean busy = MatchAllocator.hasActiveMatch() || isAnyVoteActive() || MatchAllocator.isCycleBusy();
        if (!com.pwp.api.lobby.LobbyCycle.autoVoteAllowed(
                ServerConfig.isAutoStartEnabled(),
                busy,
                MatchAllocator.getLobbyPlayerCount(),
                ServerConfig.getMinPlayers(),
                com.pwp.api.time.GameClock.realMillis(),
                autoVoteNotBefore)) return;
        if (!com.pwp.api.core.MatchPolicy.canStartNewMatch()) return; // причина видна в GUI (policyReason)
        if (MapRegistry.getVotable().isEmpty()) return;
        VotingManager.startVoting();
    }

    /** Подготовка матча сорвалась окончательно: голосования этого цикла снять, авто-цикл — после паузы. */
    public static void onCycleAborted() {
        autoVoteNotBefore = com.pwp.api.time.GameClock.realMillis() + AUTO_VOTE_PAUSE_AFTER_FAIL_MS;
        stopVotesQuietly();
    }

    /**
     * Голосования кончились, а матч собрать не из чего (стороны не определились, карта пропала): снять цикл и
     * предпрогретый сервер, сказать лобби, авто-цикл — после паузы. Без этого сервер ждал настроек без срока
     * ({@code LobbyCycle} в фазе голосований таймаута не имеет), а новое голосование не начиналось.
     */
    static void abandonCycle() {
        pendingMapName = null;
        pendingLayer = null;
        modeVotes.clear();
        MatchAllocator.cancelPreparing();
        autoVoteNotBefore = com.pwp.api.time.GameClock.realMillis() + AUTO_VOTE_PAUSE_AFTER_FAIL_MS;
        broadcastPwp(ChatFormatting.RED, "pwp_lobby.msg.no_winner");
        broadcastLobbyState();
    }

    private static void stopVotesQuietly() {
        if (VotingManager.isActive()) VotingManager.stopVoting();
        if (modeVoteActive) {
            modeVoteActive = false;
            modeVotes.clear();
        }
        if (FactionVotingManager.isActive()) FactionVotingManager.stop();
        pendingMapName = null;
        pendingLayer = null;
    }

    private int stateBroadcastTicks = 0;

    @SubscribeEvent
    public void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase == TickEvent.Phase.END) return;
        VotingManager.tick();
        FactionVotingManager.tick();
        tickModeVote();
        MatchAllocator.tick();
        com.pwp.lobby.party.PartyService.tick();
        com.pwp.lobby.tournament.TournamentLauncher.tick();
        if (++autoVoteTicks >= 100) {
            autoVoteTicks = 0;
            maybeAutoStartVote();
        }

        // Авторитетное состояние лобби — раз в секунду всем игрокам
        if (++stateBroadcastTicks >= 20) {
            stateBroadcastTicks = 0;
            try {
                broadcastLobbyState();
            } catch (RuntimeException e) {
                // тик не ломаем, но причину видно в логе
                log.warn("Не удалось разослать состояние лобби", e);
            }
        }

        if (++heartbeatTicks >= 200) {
            heartbeatTicks = 0;
            int online = MatchAllocator.getLobbyPlayerCount();
            try {
                MatchInfo mi = MatchAllocator.getActiveMatch();
                // пороги сбора игроков — для «до боя не хватает N» на сайте и призыва бота (этап 9)
                Heartbeat hb = new Heartbeat("lobby", online)
                        .perf(lobbyTickMs())
                        .seeding(
                                MatchAllocator.getMinPlayers(),
                                com.pwp.api.ServerRole.settings().community().seedingBelow(),
                                // «бой вместо разминки»: разминки нет — малый бой с первого игрока
                                com.pwp.api.ServerRole.settings().community().lowOnlineBattle()
                                        ? 1
                                        : com.pwp.api.match.Seeding.WARMUP_BELOW);
                net.minecraft.server.MinecraftServer srv =
                        net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
                if (srv != null) hb.players(srv);
                if (mi != null) {
                    CoreApi.sendHeartbeat(hb.match(
                            mi.mapName,
                            mi.mode,
                            mi.blueFaction,
                            mi.redFaction,
                            mi.blueTickets,
                            mi.redTickets,
                            mi.phase.name(),
                            mi.maxPlayers,
                            mi.startedAt,
                            mi.playerCount));
                } else {
                    CoreApi.sendHeartbeat(hb);
                }
            } catch (RuntimeException e) {
                log.warn("Не удалось отправить heartbeat лобби", e);
            }
        }
    }

    // ====== Авторитетное состояние лобби ======

    /** Собрать полное состояние лобби для GUI. Сервер — единственный источник истины. */
    public static LobbyStatePacket buildStatePacket(boolean requestOpen) {
        return buildStatePacket(requestOpen, null);
    }

    /** Состояние лобби с персональным голосом игрока (playerUuid может быть null — голос не заполняется). */
    public static LobbyStatePacket buildStatePacket(boolean requestOpen, UUID playerUuid) {
        MatchInfo mi = MatchAllocator.getActiveMatch();

        int phase;
        int remaining = 0;
        int totalVotes = 0;
        String leading = null;
        if (mi != null) {
            phase = mi.phase == MatchAllocator.MatchPhase.STARTING
                    ? LobbyStatePacket.PHASE_MATCH_STARTING
                    : LobbyStatePacket.PHASE_MATCH_PLAYING;
        } else if (VotingManager.isActive()) {
            phase = LobbyStatePacket.PHASE_MAP_VOTE;
            remaining = VotingManager.getRemainingSeconds();
            totalVotes = VotingManager.getVoteCount();
            leading = VotingManager.getLeadingMap();
        } else if (modeVoteActive) {
            phase = LobbyStatePacket.PHASE_MODE_VOTE;
            remaining = getModeVoteRemainingSeconds();
            totalVotes = modeVotes.size();
        } else if (FactionVotingManager.isActive()) {
            phase = LobbyStatePacket.PHASE_FACTION_VOTE;
            remaining = FactionVotingManager.getRemainingSeconds();
            totalVotes = FactionVotingManager.getVoteCount();
        } else {
            phase = LobbyStatePacket.PHASE_IDLE;
        }

        String mode = modeVoteWinner != null ? modeVoteWinner : (mi != null ? mi.mode : "aas");

        // Варианты голосования за слой (всегда — клиент может открыть вкладку в любой момент): идёт или было
        // голосование — его слои; иначе по обычному слою каждой карты (превью)
        List<com.pwp.api.match.layer.Layer> options = VotingManager.getOffered();
        if (options.isEmpty()) {
            List<com.pwp.api.match.layer.Layer> preview = new ArrayList<>();
            for (MapConfig m : MapRegistry.getVotable()) {
                com.pwp.api.match.layer.Layer l = LobbyLayers.forMapMode(m, m.mode == null ? "aas" : m.mode);
                if (l != null) preview.add(l);
            }
            options = preview;
        }
        int ml = options.size();
        String[] mapNames = new String[ml], mapDisplayNames = new String[ml], mapDescriptions = new String[ml];
        String[] worldPaths = new String[ml], blueFactions = new String[ml], redFactions = new String[ml];
        int[] maxPlayers = new int[ml], voteCounts = new int[ml];
        String[] layerIds = new String[ml], layerModes = new String[ml], layerTimes = new String[ml];
        String[] layerWeathers = new String[ml], layerNvg = new String[ml], layerSides = new String[ml];
        int[] layerFog = new int[ml];
        for (int i = 0; i < ml; i++) {
            com.pwp.api.match.layer.Layer l = options.get(i);
            MapConfig cfg = MapRegistry.get(l.map());
            mapNames[i] = l.map();
            mapDisplayNames[i] = cfg != null ? cfg.displayName : l.map();
            mapDescriptions[i] = cfg != null && cfg.description != null ? cfg.description : "";
            worldPaths[i] = cfg != null ? cfg.worldPath : "";
            blueFactions[i] = l.fixedSides() ? l.factions().get(0) : cfg != null ? cfg.teams.BLUE.faction : "";
            redFactions[i] = l.fixedSides() ? l.factions().get(1) : cfg != null ? cfg.teams.RED.faction : "";
            maxPlayers[i] = cfg == null ? 0 : com.pwp.api.match.GameModes.playerCap(l.mode(), cfg.maxPlayers);
            voteCounts[i] = VotingManager.getVoteCountForMap(l.id());
            layerIds[i] = l.id();
            layerModes[i] = l.mode();
            layerTimes[i] = l.time().id();
            layerWeathers[i] = l.weather().id();
            layerFog[i] = l.fogDistance();
            layerNvg[i] = l.nvgAvailable() ? l.nvg().id() : "none";
            layerSides[i] =
                    l.fixedSides() ? l.factions().get(0) + "," + l.factions().get(1) : "";
        }

        // Режимы
        int modeCountsLen = MODE_NAMES.length;
        int[] modeVoteCounts = new int[modeCountsLen];
        for (int i = 0; i < modeCountsLen; i++) {
            String mn = MODE_NAMES[i];
            modeVoteCounts[i] =
                    (int) modeVotes.values().stream().filter(v -> v.equals(mn)).count();
        }

        // Фракции
        String[] t1f = FactionVotingManager.getTeam1Factions();
        String[] t2f = FactionVotingManager.getTeam2Factions();
        int[] t1v = FactionVotingManager.getTeam1Votes();
        int[] t2v = FactionVotingManager.getTeam2Votes();

        // Матч
        String matchMapDisplay = "",
                matchModeDisplay = "",
                matchWorldPath = "",
                matchBlueFaction = "",
                matchRedFaction = "",
                matchStatus = "";
        int matchBlueTickets = 0,
                matchRedTickets = 0,
                matchServerId = -1,
                matchElapsed = 0,
                matchPlayers = 0,
                matchMaxPlayers = 0;
        boolean matchCanJoin = false;
        if (mi != null) {
            matchMapDisplay = mi.displayName;
            matchModeDisplay = mi.modeDisplayName;
            matchWorldPath = mi.worldPath != null ? mi.worldPath : "";
            matchBlueFaction = mi.blueFaction;
            matchRedFaction = mi.redFaction;
            matchBlueTickets = mi.blueTickets;
            matchRedTickets = mi.redTickets;
            matchServerId = mi.serverId;
            matchElapsed = mi.getElapsedSeconds();
            matchPlayers = mi.playerCount;
            matchMaxPlayers = mi.maxPlayers;
            matchCanJoin = mi.phase == MatchAllocator.MatchPhase.PLAYING;
            matchStatus = matchCanJoin ? "PLAYING" : "STARTING";
        }

        // Персональный голос игрока
        int myMapVote = -1, myModeVote = -1, myFaction1 = -1, myFaction2 = -1;
        if (playerUuid != null) {
            String mapVote = VotingManager.getVote(playerUuid);
            if (mapVote != null) {
                for (int i = 0; i < ml; i++) {
                    if (layerIds[i].equals(mapVote)) {
                        myMapVote = i;
                        break;
                    }
                }
            }
            String modeVote = modeVotes.get(playerUuid);
            if (modeVote != null) {
                for (int i = 0; i < MODE_NAMES.length; i++) {
                    if (MODE_NAMES[i].equals(modeVote)) {
                        myModeVote = i;
                        break;
                    }
                }
            }
            String[] factVote = FactionVotingManager.getVote(playerUuid);
            if (factVote != null) {
                for (int i = 0; i < t1f.length; i++) {
                    if (t1f[i].equals(factVote[0])) {
                        myFaction1 = i;
                        break;
                    }
                }
                for (int i = 0; i < t2f.length; i++) {
                    if (t2f[i].equals(factVote[1])) {
                        myFaction2 = i;
                        break;
                    }
                }
            }
        }

        // Список активных матчей (активный матч лобби показывается отдельной карточкой — исключаем дубль)
        var matches = MatchAllocator.getActiveMatches();
        List<MatchInfo> list = new ArrayList<>();
        for (MatchInfo m : matches.values()) {
            if (mi != null && m.serverId == mi.serverId) continue;
            if (m.phase == MatchAllocator.MatchPhase.PREPARING) continue; // предпрогрев — в prepState
            list.add(m);
        }
        int mc = list.size();
        int[] mServerIds = new int[mc], mBlueTickets = new int[mc], mRedTickets = new int[mc];
        int[] mPlayers = new int[mc], mMaxPlayers = new int[mc], mElapsed = new int[mc];
        String[] mDisplayNames = new String[mc], mStatuses = new String[mc];
        String[] mBlueFactions = new String[mc], mRedFactions = new String[mc], mWorldPaths = new String[mc];
        int idx = 0;
        for (MatchInfo m : list) {
            mServerIds[idx] = m.serverId;
            mDisplayNames[idx] = m.displayName;
            mStatuses[idx] = m.phase == MatchAllocator.MatchPhase.PLAYING ? "PLAYING" : "STARTING";
            mBlueTickets[idx] = m.blueTickets;
            mRedTickets[idx] = m.redTickets;
            mPlayers[idx] = m.playerCount;
            mMaxPlayers[idx] = m.maxPlayers;
            mElapsed[idx] = m.getElapsedSeconds();
            mBlueFactions[idx] = m.blueFaction;
            mRedFactions[idx] = m.redFaction;
            mWorldPaths[idx] = m.worldPath != null ? m.worldPath : "";
            idx++;
        }

        LobbyStatePacket pkt = new LobbyStatePacket(
                phase,
                remaining,
                MatchAllocator.getLobbyPlayerCount(),
                totalVotes,
                leading,
                MatchPolicy.canStartNewMatch(),
                MatchPolicy.reason(),
                mode,
                requestOpen,
                mapNames,
                mapDisplayNames,
                mapDescriptions,
                maxPlayers,
                voteCounts,
                worldPaths,
                blueFactions,
                redFactions,
                MODE_NAMES,
                MODE_DISPLAY_NAMES,
                MODE_DESCRIPTIONS,
                modeVoteCounts,
                t1f,
                t2f,
                t1v,
                t2v,
                myMapVote,
                myModeVote,
                myFaction1,
                myFaction2,
                resMap,
                resMapVotes,
                resMode,
                resModeVotes,
                resF1,
                resF1Votes,
                resF2,
                resF2Votes,
                matchMapDisplay,
                matchModeDisplay,
                matchWorldPath,
                matchBlueFaction,
                matchRedFaction,
                matchStatus,
                matchBlueTickets,
                matchRedTickets,
                matchServerId,
                matchElapsed,
                matchPlayers,
                matchMaxPlayers,
                matchCanJoin,
                mc,
                mServerIds,
                mDisplayNames,
                mStatuses,
                mBlueTickets,
                mRedTickets,
                mPlayers,
                mMaxPlayers,
                mElapsed,
                mBlueFactions,
                mRedFactions,
                mWorldPaths);
        pkt.minPlayers = ServerConfig.getMinPlayers();
        MatchAllocator.PrepView prep = MatchAllocator.prepView();
        pkt.prepState = prep.state();
        pkt.prepPercent = prep.percent();
        pkt.prepError = prep.errorKey();
        pkt.layerIds = layerIds;
        pkt.layerModes = layerModes;
        pkt.layerTimes = layerTimes;
        pkt.layerWeathers = layerWeathers;
        pkt.layerFog = layerFog;
        pkt.layerNvg = layerNvg;
        pkt.layerSides = layerSides;
        if (mi != null) {
            pkt.matchLayerTime = mi.layerTime == null ? "" : mi.layerTime;
            pkt.matchLayerWeather = mi.layerWeather == null ? "" : mi.layerWeather;
        }
        return pkt;
    }

    /**
     * Тот же пакет повторяем раз в 2 с: клиент считает себя в лобби, пока пакет свежее LobbyHud.LOBBY_STALE_MS
     * (5 с) — повтор должен быть заметно чаще порога, иначе HUD лобби «моргает» (и при TPS ниже 20 тоже).
     */
    private static final long LOBBY_STATE_RESEND_TICKS = 40L;

    private record SentState(byte[] bytes, long tick) {}

    // слабые ключи: ServerPlayer уходит при выходе/переносе; только серверный поток
    private static final java.util.Map<ServerPlayer, SentState> LAST_LOBBY_STATE = new java.util.WeakHashMap<>();

    public static void broadcastLobbyState() {
        var server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) return;
        long now = com.pwp.api.time.GameClock.serverTicks();
        // Пакет персональный — каждый игрок получает свой голос в my*Vote. Раньше уходил каждому раз в секунду
        // целиком (карты, слои, матчи) — теперь только если байты сменились
        server.getPlayerList().getPlayers().forEach(p -> {
            LobbyStatePacket pkt = buildStatePacket(false, p.getUUID());
            io.netty.buffer.ByteBuf raw = io.netty.buffer.Unpooled.buffer();
            byte[] bytes;
            try {
                LobbyStatePacket.encode(pkt, new net.minecraft.network.FriendlyByteBuf(raw));
                bytes = new byte[raw.readableBytes()];
                raw.readBytes(bytes);
            } finally {
                raw.release();
            }
            SentState last = LAST_LOBBY_STATE.get(p);
            if (last != null
                    && now - last.tick() < LOBBY_STATE_RESEND_TICKS
                    && java.util.Arrays.equals(last.bytes(), bytes)) {
                return;
            }
            LAST_LOBBY_STATE.put(p, new SentState(bytes, now));
            PacketHandler.INSTANCE.send(PacketDistributor.PLAYER.with(() -> p), pkt);
        });
    }

    public static void sendLobbyStateToPlayer(ServerPlayer player) {
        LobbyStatePacket pkt = buildStatePacket(true, player.getUUID());
        if (pkt != null) {
            PacketHandler.INSTANCE.send(PacketDistributor.PLAYER.with(() -> player), pkt);
        }
    }

    @SubscribeEvent
    public void onPlayerJoin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;

        if (isMatchServer) return;

        String uuid = player.getStringUUID();

        MatchAllocator.playerJoined(uuid);
        com.pwp.lobby.party.PartyService.onJoin(player);
        // воронка (этап 7): вход в лобби — начало новой сессии игрока (болванчиков record() пропускает)
        com.pwp.coreserver.metrics.FunnelEvents.newSession(player.getUUID());
        com.pwp.coreserver.metrics.FunnelEvents.record(player.getUUID(), com.pwp.api.progress.Funnel.Step.LOBBY);
        // «X зашёл в лобби» всем — убрано: после матча вся толпа возвращается разом, чат заливало (онлайн — в меню)

        // Сразу отправляем актуальное состояние новому игроку
        sendLobbyStateToPlayer(player);
        broadcastLobbyState();

        // идущее голосование — только вошедшему (раньше каждый вход писал всем «идёт голосование» в чат)
        if (VotingManager.isActive()) {
            player.sendSystemMessage(pwpMsg(
                    ChatFormatting.GRAY,
                    "pwp_lobby.msg.map_vote_running",
                    VotingManager.getRemainingSeconds(),
                    lobbyKey()));
        } else if (modeVoteActive) {
            player.sendSystemMessage(pwpMsg(
                    ChatFormatting.GRAY, "pwp_lobby.msg.mode_vote_running", getModeVoteRemainingSeconds(), lobbyKey()));
        } else if (FactionVotingManager.isActive()) {
            player.sendSystemMessage(pwpMsg(
                    ChatFormatting.GRAY,
                    "pwp_lobby.msg.faction_vote_running",
                    FactionVotingManager.getRemainingSeconds(),
                    lobbyKey()));
        }

        // Автозапуск голосования: автостарт + свободное лобби + minPlayers (раньше minPlayers тут не
        // проверялся — голосование шло с 1 игроком и молча упиралось в «мало игроков» только в конце)
        if (!isAnyVoteActive()) {
            maybeAutoStartVote();
            if (isAnyVoteActive()) sendLobbyStateToPlayer(player);
        }
    }

    /** Клавиша меню лобби у игрока ({@code LobbyHud.LOBBY_KEY}) — клиент сам подставит свою привязку. */
    public static Component lobbyKey() {
        return Component.keybind("key.pwp_core.lobby_menu").withStyle(ChatFormatting.YELLOW);
    }

    @SubscribeEvent
    public void onPlayerLeave(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            // голос вышедшего не в счёт: раньше он решал исход и сбивал «проголосовали все» (досрочный конец без
            // тех, кто ещё не голосовал)
            UUID id = player.getUUID();
            VotingManager.removeVote(id);
            if (modeVoteActive && !modeVoteFinished) modeVotes.remove(id);
            FactionVotingManager.removeVote(id);
            CYCLE_VOTERS.remove(id);
            MatchAllocator.playerLeft(player.getStringUUID());
            com.pwp.lobby.party.PartyService.onLeave(player);
            broadcastLobbyState();
        }
    }

    @SubscribeEvent
    public void onRegisterCommands(RegisterCommandsEvent event) {
        var dispatcher = event.getDispatcher();
        com.pwp.lobby.party.PartyCommands.register(dispatcher);

        dispatcher.register(Commands.literal("pwp")
                .then(Commands.literal("join").executes(ctx -> {
                    ServerPlayer player = ctx.getSource().getPlayerOrException();
                    MatchAllocator.joinActiveMatch(player);
                    return Command.SINGLE_SUCCESS;
                }))
                // «Выйти из очереди» в полный матч: шлёт кнопка в строке очереди (чат), ответ — плашкой
                .then(Commands.literal("queue").then(Commands.literal("leave").executes(ctx -> {
                    MatchAllocator.leaveQueue(ctx.getSource().getPlayerOrException());
                    return Command.SINGLE_SUCCESS;
                })))
                .then(Commands.literal("server")
                        .requires(s -> PwpPermissions.has(s, StaffPerm.LOBBY_CONTROL))
                        // /pwp server start — full voting cycle
                        .then(Commands.literal("start")
                                .executes(ctx -> {
                                    if (MatchAllocator.hasActiveMatch()) {
                                        ctx.getSource()
                                                .sendFailure(Component.translatable("pwp_lobby.msg.cmd.match_running"));
                                        return 0;
                                    }
                                    if (isAnyVoteActive()) {
                                        ctx.getSource()
                                                .sendFailure(Component.translatable("pwp_lobby.msg.cmd.vote_running"));
                                        return 0;
                                    }
                                    if (MatchAllocator.isCycleBusy()) {
                                        ctx.getSource()
                                                .sendFailure(Component.translatable("pwp_core.lobby.prep.error.busy"));
                                        return 0;
                                    }
                                    String err = VotingManager.startVoting();
                                    if (err != null) {
                                        // раньше startVoting молча выходил, а команда рапортовала «начато»
                                        ctx.getSource().sendFailure(Component.translatable(err));
                                        return 0;
                                    }
                                    autoVoteNotBefore = 0;
                                    ctx.getSource()
                                            .sendSuccess(
                                                    () -> Component.translatable("pwp_lobby.msg.cmd.vote_started")
                                                            .withStyle(ChatFormatting.GREEN),
                                                    false);
                                    return Command.SINGLE_SUCCESS;
                                })
                                // /pwp server start <map> — force map
                                .then(Commands.argument("map", com.mojang.brigadier.arguments.StringArgumentType.word())
                                        .suggests((ctx, builder) -> {
                                            for (MapConfig m : MapRegistry.getAll()) {
                                                builder.suggest(m.name, Component.literal(m.displayName));
                                            }
                                            return builder.buildFuture();
                                        })
                                        .executes(ctx -> {
                                            String mn = com.mojang.brigadier.arguments.StringArgumentType.getString(
                                                    ctx, "map");
                                            MapConfig map = MapRegistry.get(mn);
                                            if (map == null) {
                                                ctx.getSource()
                                                        .sendFailure(Component.translatable(
                                                                "pwp_lobby.msg.cmd.map_not_found"));
                                                return 0;
                                            }
                                            if (modeVoteActive || FactionVotingManager.isActive()) {
                                                ctx.getSource()
                                                        .sendFailure(Component.translatable(
                                                                "pwp_lobby.msg.cmd.stop_vote_first"));
                                                return 0;
                                            }
                                            // при идущем матче голосование за режим не начнётся, а поднятый
                                            // под карту сервер ждал бы настроек без срока
                                            if (MatchAllocator.hasActiveMatch()) {
                                                ctx.getSource()
                                                        .sendFailure(Component.translatable(
                                                                "pwp_lobby.msg.cmd.match_running"));
                                                return 0;
                                            }
                                            VotingManager.stopVoting();
                                            // Immediately finish map vote with forced map
                                            String err = onVoteFinished(mn);
                                            if (err != null) {
                                                ctx.getSource().sendFailure(Component.translatable(err));
                                                return 0;
                                            }
                                            ctx.getSource()
                                                    .sendSuccess(
                                                            () -> Component.translatable(
                                                                            "pwp_lobby.msg.cmd.map_forced",
                                                                            map.displayName)
                                                                    .withStyle(ChatFormatting.GREEN),
                                                            false);
                                            return Command.SINGLE_SUCCESS;
                                        })
                                        // /pwp server start <map> <mode> — force map+mode
                                        .then(Commands.argument(
                                                        "mode",
                                                        com.mojang.brigadier.arguments.StringArgumentType.word())
                                                .suggests((ctx, builder) -> {
                                                    for (var m : com.pwp.api.match.GameModes.all()) {
                                                        builder.suggest(m.id());
                                                    }
                                                    return builder.buildFuture();
                                                })
                                                .executes(ctx -> {
                                                    String mn =
                                                            com.mojang.brigadier.arguments.StringArgumentType.getString(
                                                                    ctx, "map");
                                                    String md =
                                                            com.mojang.brigadier.arguments.StringArgumentType.getString(
                                                                    ctx, "mode");
                                                    if (com.pwp.api.match.GameModes.byId(md) == null) {
                                                        ctx.getSource()
                                                                .sendFailure(Component.translatable(
                                                                        "pwp_lobby.msg.cmd.mode_invalid"));
                                                        return 0;
                                                    }
                                                    MapConfig map = MapRegistry.get(mn);
                                                    if (map == null) {
                                                        ctx.getSource()
                                                                .sendFailure(Component.translatable(
                                                                        "pwp_lobby.msg.cmd.map_not_found"));
                                                        return 0;
                                                    }
                                                    if (isAnyVoteActive()) {
                                                        ctx.getSource()
                                                                .sendFailure(Component.translatable(
                                                                        "pwp_lobby.msg.cmd.stop_vote_first"));
                                                        return 0;
                                                    }
                                                    // голосование за стороны при идущем матче не начнётся — сервер
                                                    // предпрогрева повис бы без настроек
                                                    if (MatchAllocator.hasActiveMatch()) {
                                                        ctx.getSource()
                                                                .sendFailure(Component.translatable(
                                                                        "pwp_lobby.msg.cmd.match_running"));
                                                        return 0;
                                                    }
                                                    // Force map + mode: simulate vote results
                                                    pendingMapName = mn;
                                                    modeVoteWinner = md;
                                                    LobbyMod.broadcastPwp(
                                                            ChatFormatting.GREEN,
                                                            "pwp_lobby.msg.forced_map_mode",
                                                            map.displayName,
                                                            md.toUpperCase());
                                                    String err = prewarmIfEnabled(map);
                                                    List<String> available = getAvailableFactions(map);
                                                    if (err == null && available.size() >= 2) {
                                                        FactionVotingManager.startFactionVoting(mn, available);
                                                    } else if (err == null) {
                                                        err = startMatchAfterFactionVote(map, "usa", "russia");
                                                    }
                                                    if (err != null) {
                                                        ctx.getSource().sendFailure(Component.translatable(err));
                                                        return 0;
                                                    }
                                                    ctx.getSource()
                                                            .sendSuccess(
                                                                    () -> Component.translatable(
                                                                                    "pwp_lobby.msg.cmd.map_mode_forced")
                                                                            .withStyle(ChatFormatting.GREEN),
                                                                    false);
                                                    return Command.SINGLE_SUCCESS;
                                                })
                                                // /pwp server start <map> <mode> <blue> <red> — instant match
                                                .then(Commands.argument(
                                                                "blue",
                                                                com.mojang.brigadier.arguments.StringArgumentType
                                                                        .word())
                                                        .then(Commands.argument(
                                                                        "red",
                                                                        com.mojang.brigadier.arguments
                                                                                .StringArgumentType.word())
                                                                .executes(ctx -> {
                                                                    String mn = com.mojang.brigadier.arguments
                                                                            .StringArgumentType.getString(ctx, "map");
                                                                    String md = com.mojang.brigadier.arguments
                                                                            .StringArgumentType.getString(ctx, "mode");
                                                                    String bl = com.mojang.brigadier.arguments
                                                                            .StringArgumentType.getString(ctx, "blue");
                                                                    String re = com.mojang.brigadier.arguments
                                                                            .StringArgumentType.getString(ctx, "red");
                                                                    if (com.pwp.api.match.GameModes.byId(md) == null) {
                                                                        ctx.getSource()
                                                                                .sendFailure(
                                                                                        Component.translatable(
                                                                                                "pwp_lobby.msg.cmd.mode_invalid_short"));
                                                                        return 0;
                                                                    }
                                                                    MapConfig map = MapRegistry.get(mn);
                                                                    if (map == null) {
                                                                        ctx.getSource()
                                                                                .sendFailure(
                                                                                        Component.translatable(
                                                                                                "pwp_lobby.msg.cmd.map_not_found"));
                                                                        return 0;
                                                                    }
                                                                    if (isAnyVoteActive()) {
                                                                        ctx.getSource()
                                                                                .sendFailure(
                                                                                        Component.translatable(
                                                                                                "pwp_lobby.msg.cmd.stop_vote_first"));
                                                                        return 0;
                                                                    }
                                                                    pendingMapName = mn;
                                                                    modeVoteWinner = md;
                                                                    String err =
                                                                            startMatchAfterFactionVote(map, bl, re);
                                                                    if (err != null) {
                                                                        // раньше: «Матч запущен» при отказе (мало
                                                                        // игроков)
                                                                        ctx.getSource()
                                                                                .sendFailure(
                                                                                        Component.translatable(err));
                                                                        return 0;
                                                                    }
                                                                    ctx.getSource()
                                                                            .sendSuccess(
                                                                                    () -> Component.translatable(
                                                                                                    "pwp_lobby.msg.cmd.match_started",
                                                                                                    map.displayName,
                                                                                                    bl,
                                                                                                    re)
                                                                                            .withStyle(
                                                                                                    ChatFormatting
                                                                                                            .GREEN),
                                                                                    false);
                                                                    return Command.SINGLE_SUCCESS;
                                                                }))))))
                        // /pwp server stop
                        .then(Commands.literal("stop").executes(ctx -> {
                            MatchInfo mi = MatchAllocator.getActiveMatch();
                            if (mi == null) {
                                ctx.getSource().sendFailure(Component.translatable("pwp_lobby.msg.cmd.no_match"));
                                return 0;
                            }
                            MatchAllocator.requestMatchStop(mi.serverId);
                            ctx.getSource()
                                    .sendSuccess(() -> Component.translatable("pwp_lobby.msg.cmd.stopping"), true);
                            return Command.SINGLE_SUCCESS;
                        }))
                        // /pwp server layer <id> — запустить слой сейчас; nextlayer <id|clear> — следующий слой
                        .then(Commands.literal("layer")
                                .then(Commands.argument("id", com.mojang.brigadier.arguments.StringArgumentType.word())
                                        .suggests((ctx, builder) -> {
                                            for (var l : MapRegistry.votableLayers()) builder.suggest(l.id());
                                            return builder.buildFuture();
                                        })
                                        .executes(ctx -> layerCommand(
                                                ctx.getSource(),
                                                LobbyLayers.Op.START,
                                                com.mojang.brigadier.arguments.StringArgumentType.getString(
                                                        ctx, "id")))))
                        .then(Commands.literal("nextlayer")
                                .then(Commands.literal("clear")
                                        .executes(ctx -> layerCommand(ctx.getSource(), LobbyLayers.Op.CLEAR_NEXT, "")))
                                .then(Commands.argument("id", com.mojang.brigadier.arguments.StringArgumentType.word())
                                        .suggests((ctx, builder) -> {
                                            for (var l : MapRegistry.votableLayers()) builder.suggest(l.id());
                                            return builder.buildFuture();
                                        })
                                        .executes(ctx -> layerCommand(
                                                ctx.getSource(),
                                                LobbyLayers.Op.NEXT,
                                                com.mojang.brigadier.arguments.StringArgumentType.getString(
                                                        ctx, "id")))))
                        // /pwp server stopvote
                        .then(Commands.literal("stopvote").executes(ctx -> {
                            if (stopAllVotes()) {
                                ctx.getSource()
                                        .sendSuccess(
                                                () -> Component.translatable("pwp_lobby.msg.cmd.vote_stopped"), true);
                                return Command.SINGLE_SUCCESS;
                            }
                            ctx.getSource().sendFailure(Component.translatable("pwp_lobby.msg.cmd.no_vote"));
                            return 0;
                        }))
                        // /pwp server prewarm on|off — предпрогрев матч-сервера (этап 5, по умолчанию вкл.)
                        .then(Commands.literal("prewarm")
                                .then(Commands.literal("on").executes(ctx -> {
                                    ServerConfig.setPrewarm(
                                            true, PwpPermissions.has(ctx.getSource(), StaffPerm.SERVER_PERSIST));
                                    ctx.getSource()
                                            .sendSuccess(
                                                    () -> Component.translatable("pwp_lobby.msg.cmd.prewarm_on"), true);
                                    return Command.SINGLE_SUCCESS;
                                }))
                                .then(Commands.literal("off").executes(ctx -> {
                                    ServerConfig.setPrewarm(
                                            false, PwpPermissions.has(ctx.getSource(), StaffPerm.SERVER_PERSIST));
                                    ctx.getSource()
                                            .sendSuccess(
                                                    () -> Component.translatable("pwp_lobby.msg.cmd.prewarm_off"),
                                                    true);
                                    return Command.SINGLE_SUCCESS;
                                })))
                        // /pwp server autostart on|off
                        .then(Commands.literal("autostart")
                                .then(Commands.literal("on").executes(ctx -> {
                                    ServerConfig.setAutoStartEnabled(
                                            true, PwpPermissions.has(ctx.getSource(), StaffPerm.SERVER_PERSIST));
                                    ctx.getSource()
                                            .sendSuccess(
                                                    () -> Component.translatable("pwp_lobby.msg.cmd.autostart_on"),
                                                    true);
                                    return Command.SINGLE_SUCCESS;
                                }))
                                .then(Commands.literal("off").executes(ctx -> {
                                    ServerConfig.setAutoStartEnabled(
                                            false, PwpPermissions.has(ctx.getSource(), StaffPerm.SERVER_PERSIST));
                                    ctx.getSource()
                                            .sendSuccess(
                                                    () -> Component.translatable("pwp_lobby.msg.cmd.autostart_off"),
                                                    true);
                                    return Command.SINGLE_SUCCESS;
                                })))
                        // /pwp server maxmatches <n>
                        .then(Commands.literal("maxmatches")
                                .then(Commands.argument(
                                                "count", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1))
                                        .executes(ctx -> {
                                            int n = com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(
                                                    ctx, "count");
                                            ServerConfig.setMaxMatches(
                                                    n, PwpPermissions.has(ctx.getSource(), StaffPerm.SERVER_PERSIST));
                                            ctx.getSource()
                                                    .sendSuccess(
                                                            () -> Component.translatable(
                                                                    "pwp_lobby.msg.cmd.max_matches", n),
                                                            true);
                                            return Command.SINGLE_SUCCESS;
                                        })))
                        // /pwp server status
                        .then(Commands.literal("status").executes(ctx -> {
                            MatchInfo mi = MatchAllocator.getActiveMatch();
                            MutableComponent sb = Component.empty();
                            sb.append(pwpMsg(ChatFormatting.WHITE, "pwp_lobby.msg.status.title"))
                                    .append("\n");
                            sb.append(Component.translatable(
                                            "pwp_lobby.msg.status.matches",
                                            MatchAllocator.getActiveMatches().size(),
                                            ServerConfig.getMaxMatches()))
                                    .append("\n");
                            sb.append(Component.translatable(
                                            "pwp_lobby.msg.status.autostart",
                                            Component.translatable(
                                                    ServerConfig.isAutoStartEnabled()
                                                            ? "pwp_lobby.msg.status.on"
                                                            : "pwp_lobby.msg.status.off")))
                                    .append("\n");
                            sb.append(Component.translatable(
                                            "pwp_lobby.msg.status.prewarm",
                                            Component.translatable(
                                                    ServerConfig.isPrewarm()
                                                            ? "pwp_lobby.msg.status.on"
                                                            : "pwp_lobby.msg.status.off"),
                                            ServerConfig.getMinPlayers()))
                                    .append("\n");
                            MatchAllocator.PrepView pv = MatchAllocator.prepView();
                            if (pv.state() != 0) {
                                sb.append(Component.translatable(
                                                "pwp_lobby.msg.status.prep",
                                                pv.state(),
                                                pv.percent(),
                                                pv.errorKey() != null ? Component.translatable(pv.errorKey()) : ""))
                                        .append("\n");
                            }
                            if (mi != null) {
                                sb.append(Component.translatable(
                                                "pwp_lobby.msg.status.active",
                                                mi.displayName,
                                                mi.blueFaction,
                                                mi.redFaction))
                                        .append("\n");
                                sb.append(Component.translatable(
                                        "pwp_lobby.msg.status.phase",
                                        String.valueOf(mi.phase),
                                        mi.playerCount,
                                        mi.maxPlayers));
                            } else if (VotingManager.isActive()) {
                                sb.append(Component.translatable(
                                        "pwp_lobby.msg.status.map_vote", VotingManager.getRemainingSeconds()));
                            } else if (modeVoteActive) {
                                sb.append(Component.translatable(
                                        "pwp_lobby.msg.status.mode_vote", getModeVoteRemainingSeconds()));
                            } else if (FactionVotingManager.isActive()) {
                                sb.append(Component.translatable(
                                        "pwp_lobby.msg.status.faction_vote",
                                        FactionVotingManager.getRemainingSeconds()));
                            } else {
                                sb.append(Component.translatable("pwp_lobby.msg.status.idle"));
                            }
                            ctx.getSource().sendSuccess(() -> sb, false);
                            return Command.SINGLE_SUCCESS;
                        })))
                .executes(ctx -> {
                    ServerPlayer player = ctx.getSource().getPlayerOrException();
                    // Без побочных эффектов: просто шлём актуальное состояние (сервер и так пушит его каждую секунду)
                    sendLobbyStateToPlayer(player);
                    return Command.SINGLE_SUCCESS;
                }));

        // голоса приходят из меню лобби (клик по карточке шлёт команду) и вручную: ответ — плашкой над хотбаром
        // (PlayerFeedback), не строкой чата на каждый клик; отказ — с причиной
        dispatcher.register(Commands.literal("votemap")
                .then(Commands.argument("name", com.mojang.brigadier.arguments.StringArgumentType.word())
                        .suggests((ctx, builder) -> {
                            for (MapConfig m : MapRegistry.getVotable()) {
                                builder.suggest(m.name);
                            }
                            return builder.buildFuture();
                        })
                        .executes(ctx -> {
                            String mapName = ctx.getArgument("name", String.class);
                            ServerPlayer player = ctx.getSource().getPlayerOrException();
                            return voteReply(
                                    player,
                                    VotingManager.voteResult(player.getUUID(), mapName),
                                    layerLabel(mapName),
                                    "pwp_lobby.msg.cmd.vote_inactive");
                        })));

        // голос за слой (клиент шлёт из карточки голосования; /votemap <карта> — голос за первый слой карты)
        dispatcher.register(Commands.literal("votelayer")
                .then(Commands.argument("id", com.mojang.brigadier.arguments.StringArgumentType.word())
                        .suggests((ctx, builder) -> {
                            for (var l : VotingManager.getOffered()) builder.suggest(l.id());
                            return builder.buildFuture();
                        })
                        .executes(ctx -> {
                            String id = ctx.getArgument("id", String.class);
                            ServerPlayer player = ctx.getSource().getPlayerOrException();
                            return voteReply(
                                    player,
                                    VotingManager.voteResult(player.getUUID(), id),
                                    layerLabel(id),
                                    "pwp_lobby.msg.cmd.vote_inactive");
                        })));

        dispatcher.register(Commands.literal("votemode")
                .then(Commands.argument("mode", com.mojang.brigadier.arguments.StringArgumentType.word())
                        .suggests((ctx, builder) -> {
                            for (String m : MODE_NAMES) {
                                builder.suggest(m);
                            }
                            return builder.buildFuture();
                        })
                        .executes(ctx -> {
                            String modeName = ctx.getArgument("mode", String.class);
                            ServerPlayer player = ctx.getSource().getPlayerOrException();
                            return voteReply(
                                    player,
                                    voteMode(player.getUUID(), modeName),
                                    modeName(modeName),
                                    "pwp_lobby.msg.cmd.mode_vote_inactive");
                        })));

        dispatcher.register(Commands.literal("votefaction")
                .then(Commands.argument("blue", com.mojang.brigadier.arguments.StringArgumentType.word())
                        .then(Commands.argument("red", com.mojang.brigadier.arguments.StringArgumentType.word())
                                .executes(ctx -> {
                                    String blue = ctx.getArgument("blue", String.class);
                                    String red = ctx.getArgument("red", String.class);
                                    ServerPlayer player = ctx.getSource().getPlayerOrException();
                                    return voteReply(
                                            player,
                                            FactionVotingManager.vote(player.getUUID(), blue, red),
                                            Component.translatable(
                                                    "pwp_core.lobby.versus", factionName(blue), factionName(red)),
                                            "pwp_lobby.msg.cmd.faction_vote_inactive");
                                }))));
    }

    /** Ответ на голос плашкой: принят — «Ваш голос: …», нет — причина. */
    /**
     * Ответ игроку на голос — плашкой над хотбаром, не строкой чата: принят — «Ваш голос: …», смена и повтор —
     * подсказка, нет варианта или голосование закрыто ({@code closedKey}) — отказ с причиной.
     */
    private static int voteReply(ServerPlayer player, VoteResult r, Component choice, String closedKey) {
        switch (r) {
            case ACCEPTED -> com.pwp.api.util.PlayerFeedback.info(player, "pwp_lobby.msg.cmd.voted_for", choice);
            case CHANGED -> com.pwp.api.util.PlayerFeedback.info(player, "pwp_lobby.msg.cmd.vote_changed");
            case SAME -> com.pwp.api.util.PlayerFeedback.info(player, "pwp_lobby.msg.cmd.vote_same");
            case INVALID -> com.pwp.api.util.PlayerFeedback.deny(player, "pwp_lobby.msg.cmd.vote_invalid");
            case CLOSED -> com.pwp.api.util.PlayerFeedback.deny(player, closedKey);
        }
        return r == VoteResult.ACCEPTED || r == VoteResult.CHANGED ? Command.SINGLE_SUCCESS : 0;
    }

    /** Подпись варианта голосования за слой по id слоя или имени карты. */
    private static Component layerLabel(String idOrMap) {
        for (var l : VotingManager.getOffered()) {
            if (l.id().equalsIgnoreCase(idOrMap) || l.map().equalsIgnoreCase(idOrMap)) {
                return VotingManager.layerName(l);
            }
        }
        return Component.literal(idOrMap);
    }

    /** Имя фракции игроку ({@code pwp_core.faction.<id>}, нет ключа — id). */
    private static Component factionName(String id) {
        return Component.translatableWithFallback("pwp_core.faction." + id, id);
    }

    /**
     * Строка цикла лобби (голосования, таймеры, итоги, запуск матча) в чат — всем, кроме тех, кто на стрельбище
     * ({@link com.pwp.api.lobby.LobbyQuiet#cycleChat}): им фаза и таймер видны в плашке HUD.
     */
    public static void serverBroadcast(Component msg) {
        var server = ServerLifecycleHooks.getCurrentServer();
        if (server != null) {
            server.getPlayerList().getPlayers().forEach(p -> {
                if (hearsCycle(p)) p.sendSystemMessage(msg, false);
            });
        }
    }

    /** Слать ли игроку строки цикла лобби в чат (на стрельбище — нет, {@link com.pwp.api.lobby.LobbyQuiet}). */
    public static boolean hearsCycle(ServerPlayer p) {
        return com.pwp.api.lobby.LobbyQuiet.cycleChat(com.pwp.api.lobby.LobbyPresence.atRange(p));
    }

    /** Голосовавшие в текущем цикле (карта, режим, стороны): их перебрасывает в матч и со стрельбища. */
    private static final Set<UUID> CYCLE_VOTERS = java.util.concurrent.ConcurrentHashMap.newKeySet();

    /** Игрок проголосовал в этом цикле. */
    public static void noteVote(UUID uuid) {
        CYCLE_VOTERS.add(uuid);
    }

    /** Голосовал ли игрок в текущем цикле. */
    public static boolean votedThisCycle(UUID uuid) {
        return CYCLE_VOTERS.contains(uuid);
    }

    /** Новый цикл (голосование за карту началось) — прошлые голоса не в счёт. */
    public static void newCycle() {
        CYCLE_VOTERS.clear();
        // итоги прошлого цикла — не в «лист голосования» нового (карта › режим › стороны заполняются заново)
        resMap = resMode = resF1 = resF2 = null;
        resMapVotes = resModeVotes = resF1Votes = resF2Votes = 0;
    }

    /** «[PWP] текст» из lang: префикс жёлтый, текст цвета color, аргументы-не-компоненты — жёлтые. */
    public static MutableComponent pwpMsg(ChatFormatting color, String key, Object... args) {
        Object[] a = new Object[args.length];
        for (int i = 0; i < args.length; i++) {
            a[i] = args[i] instanceof Component c
                    ? c
                    : Component.literal(String.valueOf(args[i])).withStyle(ChatFormatting.YELLOW);
        }
        return Component.literal("[PWP] ")
                .withStyle(ChatFormatting.YELLOW)
                .append(Component.translatable(key, a).withStyle(color));
    }

    public static void broadcastPwp(ChatFormatting color, String key, Object... args) {
        serverBroadcast(pwpMsg(color, key, args));
    }

    /** Команда слоёв (фолбэк F6 → «Лобби» → «Слои»): действие + запись в аудит. */
    private static int layerCommand(net.minecraft.commands.CommandSourceStack src, LobbyLayers.Op op, String id) {
        String err = LobbyLayers.admin(op, id);
        com.pwp.coreclient.network.data.AdminAudit.recordSource(
                src,
                "lobby.layer." + op.name().toLowerCase(java.util.Locale.ROOT),
                id,
                err == null ? com.pwp.api.admin.AuditTrail.Result.OK : com.pwp.api.admin.AuditTrail.Result.FAILED,
                err);
        if (err != null) {
            src.sendFailure(Component.translatable(err));
            return 0;
        }
        src.sendSuccess(
                () -> Component.translatable("pwp_core.admin.layers.done").withStyle(ChatFormatting.GREEN), true);
        return Command.SINGLE_SUCCESS;
    }

    /**
     * Слой выбран (голосованием, ротацией или админом): карта и режим известны — сервер поднимается сразу, фаза
     * режима пропускается (один вариант), стороны — голосованием или закреплены слоем. null — цикл продолжается.
     */
    public static String onLayerChosen(com.pwp.api.match.layer.Layer layer) {
        String err = onVoteFinished(layer.map(), layer);
        return err;
    }

    /** Карта выбрана мимо слоёв (админ {@code /pwp server start <карта>}): режим — голосованием, как раньше. */
    public static String onVoteFinished(String mapName) {
        return onVoteFinished(mapName, null);
    }

    private static String onVoteFinished(String mapName, com.pwp.api.match.layer.Layer layer) {
        MapConfig map = MapRegistry.get(mapName);
        if (map == null) return "pwp_core.lobby.prep.error.no_map";

        var server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) return "pwp_core.admin.error.internal";

        // этап 5: сервер начинает подниматься сразу — режим/фракции дотянутся файлом настроек
        String err = prewarmIfEnabled(map);
        if (err != null) {
            pendingMapName = null;
            autoVoteNotBefore = com.pwp.api.time.GameClock.realMillis() + AUTO_VOTE_PAUSE_AFTER_FAIL_MS;
            broadcastLobbyState();
            return err;
        }
        pendingMapName = mapName;
        pendingLayer = layer;
        startModeVoting();
        return null;
    }

    private static String prewarmIfEnabled(MapConfig map) {
        return ServerConfig.isPrewarm() ? MatchAllocator.prepare(map) : null;
    }

    // ====== MODE VOTING ======

    public static void startModeVoting() {
        if (MatchAllocator.hasActiveMatch() || isAnyVoteActive()) {
            return;
        }
        if (pendingMapName == null) return;
        if (pendingLayer != null) {
            // у слоя один режим — голосовать не за что (сидинг уже учтён при выборе вариантов слоя)
            var m = com.pwp.api.match.GameModes.orAas(pendingLayer.mode());
            MODE_NAMES = new String[] {m.id()};
            MODE_DISPLAY_NAMES = new String[] {m.displayName()};
            MODE_DESCRIPTIONS = new String[] {m.description()};
        } else {
            setModesFor(MapRegistry.get(pendingMapName));
        }

        modeVoteActive = true;
        modeVoteFinished = false;
        modeVoteWinner = null;
        modeVotes.clear();
        modeVoteStartTime = GameClock.realMillis();

        if (MODE_NAMES.length == 1) {
            // один режим (сидинг: «Разминка»/«Микро») — голосовать не за что, как с одной картой
            log.info("Mode vote skipped: single mode {}", MODE_NAMES[0]);
            finishModeVote();
            return;
        }

        String modeList = String.join(", ", MODE_DISPLAY_NAMES);
        broadcastPwp(ChatFormatting.WHITE, "pwp_lobby.msg.mode_vote_started", modeList);
        serverBroadcast(Component.translatable("pwp_lobby.msg.mode_vote_hint", lobbyKey())
                .withStyle(ChatFormatting.GRAY));
        broadcastLobbyState();
    }

    /** Голос за режим: принят, сменён, повтор, нет такого варианта, голосование закрыто. */
    public static VoteResult voteMode(UUID playerUuid, String modeName) {
        if (!modeVoteActive || modeVoteFinished) return VoteResult.CLOSED;
        if (!Arrays.asList(MODE_NAMES).contains(modeName)) return VoteResult.INVALID;
        String current = modeVotes.get(playerUuid);
        if (modeName.equals(current)) return VoteResult.SAME;
        modeVotes.put(playerUuid, modeName);
        com.pwp.coreserver.metrics.FunnelEvents.record(playerUuid, com.pwp.api.progress.Funnel.Step.VOTE);
        noteVote(playerUuid);
        modeLastVoteAt = GameClock.realMillis();
        broadcastLobbyState();
        return current == null ? VoteResult.ACCEPTED : VoteResult.CHANGED;
    }

    private static long modeLastVoteAt;

    private static void tickModeVote() {
        if (!modeVoteActive || modeVoteFinished) return;
        long now = GameClock.realMillis();
        if (com.pwp.api.lobby.VoteEarlyEnd.shouldEnd(
                modeVotes.size(), MatchAllocator.getLobbyPlayerCount(), modeLastVoteAt, now)) {
            modeLastVoteAt = 0;
            finishModeVote();
            return;
        }
        long elapsed = now - modeVoteStartTime;
        int remaining = modeVoteDurationSec - (int) (elapsed / 1000);

        // таймер — в меню лобби и в HUD; в чат не пишем
        if (elapsed >= modeVoteDurationSec * 1000L) {
            finishModeVote();
        }
    }

    private static void finishModeVote() {
        if (modeVoteFinished) return;
        modeVoteFinished = true;
        modeVoteActive = false;

        List<String> offeredModes = Arrays.asList(MODE_NAMES);
        Map<String, Integer> counts = com.pwp.api.lobby.VoteTally.count(modeVotes.values(), offeredModes);

        // один режим (слой, сидинг) — голосования не было: строки «итоги режима» и «режим: …» в чате не нужны,
        // слой уже объявлен строкой «Следующий бой: …»
        boolean voted = MODE_NAMES.length > 1;
        // итоги по вариантам — в меню лобби; в чат — только победитель
        // ничья — жребий среди лидеров; без голосов — первый предложенный режим (раньше всегда AAS)
        modeVoteWinner = com.pwp.api.lobby.VoteTally.winner(counts, offeredModes, new Random());
        if (modeVoteWinner == null) modeVoteWinner = "aas";

        // имя режима, не id (раньше в чат шло «MICRO» вместо «Плацдарм»)
        if (voted) broadcastPwp(ChatFormatting.GREEN, "pwp_lobby.msg.mode_winner", modeName(modeVoteWinner));
        recordResult("MODE", modeVoteWinner, counts.getOrDefault(modeVoteWinner, 0));
        broadcastLobbyState();

        if (pendingMapName != null) {
            MapConfig map = MapRegistry.get(pendingMapName);
            if (map != null) {
                List<String> available = (map.availableFactions != null && !map.availableFactions.isEmpty())
                        ? new ArrayList<>(map.availableFactions)
                        : new ArrayList<>(Arrays.asList(
                                "ukraine", "russia", "usa", "nato", "insurgency", "pmc", "germany", "militia"));
                if (pendingLayer != null && pendingLayer.fixedSides()) {
                    // слой закрепил стороны — голосования за стороны нет
                    startMatchAfterFactionVote(
                            map,
                            pendingLayer.factions().get(0),
                            pendingLayer.factions().get(1));
                    return;
                }
                if (pendingLayer != null && !pendingLayer.factions().isEmpty()) {
                    available = new ArrayList<>(pendingLayer.factions());
                }
                if (available.size() >= 2) {
                    FactionVotingManager.startFactionVoting(pendingMapName, available);
                } else {
                    startMatchAfterFactionVote(map, "usa", "russia");
                }
            } else {
                // карта пропала из реестра (правка map_config) — поднятый под неё сервер не держать
                abandonCycle();
            }
        } else {
            pendingMapName = null;
            modeVotes.clear();
        }
    }

    private static List<String> getAvailableFactions(MapConfig map) {
        return (map.availableFactions != null && !map.availableFactions.isEmpty())
                ? new ArrayList<>(map.availableFactions)
                : new ArrayList<>(
                        Arrays.asList("ukraine", "russia", "usa", "nato", "insurgency", "pmc", "germany", "militia"));
    }

    /** Все голосования завершены: настройки → матч-серверу. null — принято, иначе ключ ошибки (уже в чате). */
    public static String startMatchAfterFactionVote(MapConfig map, String blueFaction, String redFaction) {
        // история фракций — для «без повторов 5 раундов» (FactionRotation)
        LobbyLayers.update(st -> st.playedFactions(blueFaction, redFaction));
        boolean isInvasion = modeVoteWinner != null && modeVoteWinner.equals("invasion");
        boolean invasionDefenderIsRed = true;

        // тикеты режима по умолчанию (этап 7b): у «Стычки» — половина тикетов карты
        String modeId = modeVoteWinner != null ? modeVoteWinner : "aas";
        int blueTickets = com.pwp.api.match.GameModes.ticketsFor(modeId, map.teams.BLUE.tickets);
        int redTickets = com.pwp.api.match.GameModes.ticketsFor(modeId, map.teams.RED.tickets);
        if (isInvasion && map.modes != null && map.modes.containsKey("invasion")) {
            var invConfig = map.modes.get("invasion");
            if (invasionDefenderIsRed) {
                blueTickets = invConfig.attackerTickets;
                redTickets = invConfig.defenderTickets;
            } else {
                blueTickets = invConfig.defenderTickets;
                redTickets = invConfig.attackerTickets;
            }
        }

        // паттерн точек: свой у режима (map_config.modes.<режим>.pattern — участок «Микро», точка «Разминки»),
        // иначе случайный из незакреплённых за режимами (ModePatterns); -1 — capturePoints карты
        List<String> patternNames = new ArrayList<>();
        if (map.capturePointPatterns != null) for (var p : map.capturePointPatterns) patternNames.add(p.name);
        Map<String, String> modePatterns = new HashMap<>();
        if (map.modes != null) {
            map.modes.forEach((id, cfg) -> {
                if (cfg != null && cfg.pattern != null) modePatterns.put(id, cfg.pattern);
            });
        }
        // слой без пары «карта + режим» (форс-старт мимо голосования) — обычный слой этой пары
        com.pwp.api.match.layer.Layer layer = pendingLayer != null
                        && pendingLayer.map().equals(map.name)
                        && pendingLayer.mode().equalsIgnoreCase(modeId)
                ? pendingLayer
                : LobbyLayers.forMapMode(map, modeId);
        int patternIndex = com.pwp.api.match.ModePatterns.choose(modeId, patternNames, modePatterns, new Random());
        if (layer != null && layer.pattern() != null) {
            // слой задал раскладку точек (как «_v1/_v2» в Squad)
            for (int i = 0; i < patternNames.size(); i++) {
                if (layer.pattern().equalsIgnoreCase(patternNames.get(i))) patternIndex = i;
            }
        }
        String own = com.pwp.api.match.ModePatterns.ownPattern(modeId, modePatterns);
        if (own != null && (patternIndex < 0 || !own.equalsIgnoreCase(patternNames.get(patternIndex)))) {
            log.warn("Mode {}: pattern '{}' not found in {}", modeId, own, map.name);
        }
        // раскладка точек игроку не нужна в чате (увидит на карте) — только в лог
        if (patternIndex >= 0) log.info("Pattern: {}", patternNames.get(patternIndex));

        String err = MatchAllocator.startMatch(
                map,
                blueFaction,
                redFaction,
                modeVoteWinner != null ? modeVoteWinner : "aas",
                blueTickets,
                redTickets,
                invasionDefenderIsRed,
                patternIndex,
                layer);
        if (err == null) LobbyLayers.played(layer);

        pendingMapName = null;
        pendingLayer = null;
        modeVotes.clear();
        if (err != null) autoVoteNotBefore = com.pwp.api.time.GameClock.realMillis() + AUTO_VOTE_PAUSE_AFTER_FAIL_MS;
        return err;
    }

    /**
     * Остановить любое идущее голосование (карта/режим/фракции) — команда {@code stopvote} и админ-панель.
     * false — ничего не шло.
     */
    public static boolean stopAllVotes() {
        boolean any = false;
        if (VotingManager.isActive()) {
            VotingManager.stopVoting();
            any = true;
        }
        if (modeVoteActive) {
            modeVoteActive = false;
            modeVotes.clear();
            any = true;
        }
        if (FactionVotingManager.isActive()) {
            FactionVotingManager.stop();
            any = true;
        }
        pendingMapName = null;
        pendingLayer = null;
        // сервер, поднятый под эти голосования, не нужен; авто-цикл не перезапускает голосование 5 мин
        MatchAllocator.cancelPreparing();
        if (any) {
            autoVoteNotBefore = com.pwp.api.time.GameClock.realMillis() + AUTO_VOTE_PAUSE_AFTER_STOP_MS;
            broadcastPwp(ChatFormatting.WHITE, "pwp_lobby.msg.vote_stopped_admin");
        }
        broadcastLobbyState();
        return any;
    }

    /** Имя режима игроку (клиент переводит {@code pwp_core.mode.<id>}; нет ключа — id крупно). */
    static Component modeName(String id) {
        return Component.translatableWithFallback("pwp_core.mode." + id, id.toUpperCase(java.util.Locale.ROOT));
    }

    /** Режимы идущего голосования (сервис болванчиков голосует из них). */
    public static String[] modeChoices() {
        return MODE_NAMES.clone();
    }

    public static boolean isModeVoteActive() {
        return modeVoteActive;
    }

    static int getModeVoteRemainingSeconds() {
        if (!modeVoteActive) return 0;
        long elapsed = GameClock.realMillis() - modeVoteStartTime;
        int remaining = modeVoteDurationSec - (int) (elapsed / 1000);
        return Math.max(0, remaining);
    }

    /** Средний MSPT лобби для heartbeat (0 — сервер не найден). */
    private static double lobbyTickMs() {
        net.minecraft.server.MinecraftServer srv = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
        return srv == null ? 0 : srv.getAverageTickTime();
    }
}
