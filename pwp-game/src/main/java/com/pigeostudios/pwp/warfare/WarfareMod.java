package com.pigeostudios.pwp.warfare;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;
import com.pigeostudios.pwp.warfare.block.ModBlocks;
import com.pigeostudios.pwp.warfare.client.ClientConfigRegistry;
import com.pigeostudios.pwp.warfare.command.ModCommands;
import com.pigeostudios.pwp.warfare.config.MapLayoutState;
import com.pigeostudios.pwp.warfare.config.MatchConfigLoader;
import com.pigeostudios.pwp.warfare.config.WarfareConfig;
import com.pigeostudios.pwp.warfare.entity.ModEntities;
import com.pigeostudios.pwp.warfare.item.ModCreativeModeTabs;
import com.pigeostudios.pwp.warfare.item.ModItems;
import com.pigeostudios.pwp.warfare.layout.Box;
import com.pigeostudios.pwp.warfare.layout.Issue;
import com.pigeostudios.pwp.warfare.layout.LayoutDerive;
import com.pigeostudios.pwp.warfare.layout.LayoutValidator;
import com.pigeostudios.pwp.warfare.layout.MapLayout;
import com.pigeostudios.pwp.warfare.layout.MapLayout.Border;
import com.pigeostudios.pwp.warfare.layout.MapLayoutCodec;
import com.pigeostudios.pwp.warfare.layout.Team;
import com.pigeostudios.pwp.warfare.menu.ModMenuTypes;
import com.pigeostudios.pwp.warfare.network.PacketHandler;
import com.pigeostudios.pwp.warfare.server.FactionDataLoader;
import com.pigeostudios.pwp.warfare.server.MatchHeartbeatSender;
import com.pigeostudios.pwp.warfare.sound.ModSounds;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.api.config.MapConfigLegacy;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.server.ServerStartingEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig.Type;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import org.slf4j.Logger;

@Mod("pwpwarfare")
public class WarfareMod {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final java.util.concurrent.atomic.AtomicBoolean LEGACY_WARNED =
            new java.util.concurrent.atomic.AtomicBoolean();

    public WarfareMod() {
        IEventBus modEventBus = FMLJavaModLoadingContext.get().getModEventBus();
        modEventBus.addListener(this::commonSetup);
        modEventBus.addListener(this::clientSetup);
        ModLoadingContext.get().registerConfig(Type.COMMON, WarfareConfig.SPEC);
        ModLoadingContext.get().registerConfig(Type.CLIENT, WarfareConfig.CLIENT_SPEC);
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> ClientConfigRegistry::registerConfigScreen);
        ModItems.register(modEventBus);
        ModBlocks.register(modEventBus);
        ModEntities.register(modEventBus);
        ModCreativeModeTabs.register(modEventBus);
        ModMenuTypes.register(modEventBus);
        ModSounds.register(modEventBus);
        MinecraftForge.EVENT_BUS.register(this);
        // Бывшие отдельные моды, слитые в pwp-game (25.11.2026); их реестры/конфиги — с прежними именами
        new com.pigeostudios.pwp.medicine.PWPMedicine();
        new com.pigeostudios.pwp.limit.PWPLimit();
        new com.pigeostudios.pwp.movement.PWPMovement();
        new com.pwp.blastprotection.BlastProtectionMod();
        MatchHeartbeatSender.register();
        com.pigeostudios.pwp.warfare.server.LobbyHandoff.register();
        // пати (docs/SOCIAL_PLAN.md §1): состав от лобби, команда и отряд пати, онлайн матча для лобби
        com.pigeostudios.pwp.warfare.social.PartyMatch.register();
        // турниры (docs/SOCIAL_PLAN.md §3): только составы пары, команда по сетке, итог в core
        com.pigeostudios.pwp.warfare.social.TournamentMatch.register();
    }

    private void commonSetup(FMLCommonSetupEvent event) {
        event.enqueueWork(() -> {
            PacketHandler.register();
            // Правила связи дронов uncomplicated-fpv (деплой, мейн-зона) — через API мода, без миксина
            com.pigeostudios.pwp.warfare.server.DroneLinkRules.install();
            // отделки стволов — по выключателю gunFinishes (выкл: сервер снимает метки, стволы рисуются родными)
            com.pwp.cosmetics.WeaponSkinService.finishesEnabled = () -> WarfareConfig.GUN_FINISHES.get();
            com.pwp.cosmetics.WeaponSkinService.finishPacks =
                    () -> java.util.List.copyOf(WarfareConfig.GUN_FINISH_PACKS.get());
            // редкий дроп кейса в матче — строка своей команде (и модератору-наблюдателю), не всем на сервере
            com.pwp.cosmetics.CaseData.matchAnnouncer = (p, msg) -> PacketHandler.tellTeam(
                    p.server, p.getTeam() == null ? "" : p.getTeam().getName().toUpperCase(java.util.Locale.ROOT), msg);
            // игрушки лобби (сесть, пейнтбол, хлопушка) в дуэли не выдаются: инвентарь лобби отложен до конца боя
            com.pwp.lobby.gadget.LobbyGadgets.pauseWhen(com.pigeostudios.pwp.warfare.server.DuelService::inDuel);
            // Типы запросов данных warfare — в единой системе core-client
            com.pigeostudios.pwp.warfare.network.WarfareDataRequests.register();
            // админ-панель: тип adminMatch + разделы match/map
            com.pigeostudios.pwp.warfare.admin.MatchAdminPackets.registerData();
            com.pigeostudios.pwp.warfare.bots.BotPackets.registerData();
            com.pigeostudios.pwp.warfare.director.DirectorPackets.registerData();
            com.pigeostudios.pwp.warfare.admin.DivisionAdmin.registerData();
            com.pigeostudios.pwp.warfare.server.DivisionMatchup.registerData();
            com.pigeostudios.pwp.warfare.server.DivisionVoteService.registerData();
            com.pigeostudios.pwp.warfare.server.VehicleGuideData.register();
            com.pigeostudios.pwp.warfare.server.LobbyRangeService.register();
            com.pigeostudios.pwp.warfare.server.DuelService.register();
            com.pigeostudios.pwp.warfare.stats.ScoreboardData.register();
            // чат PWP (pwp-core ChatLines): «все/команда/отряд», отряд и роль для аватарки
            com.pwp.coreserver.chat.ChatLines.matchChat = com.pigeostudios.pwp.warfare.network.PacketSquadChat::route;
            com.pwp.coreserver.chat.ChatLines.sameSquad = (a, b) -> {
                var s = com.pigeostudios.pwp.warfare.network.PacketSquadChat.squadOf(a);
                return s != null && s.members.contains(b.getScoreboardName());
            };
            com.pwp.coreserver.chat.ChatLines.role = p -> com.pigeostudios.pwp.warfare.data.state.WarfareData.of(p)
                    .getString(com.pigeostudios.pwp.warfare.data.state.WarfareKeys.CURRENT_KIT);
            com.pigeostudios.pwp.warfare.server.VehicleActionService.register();
            com.pigeostudios.pwp.warfare.server.CommanderAbilities.init();
            com.pigeostudios.pwp.warfare.server.CommanderAbilities.registerData();
            com.pigeostudios.pwp.warfare.server.LogisticsService.init();
            com.pigeostudios.pwp.warfare.server.StaminaServer.init();
            com.pigeostudios.pwp.warfare.admin.PlayerAdminPackets.registerData();
            com.pigeostudios.pwp.warfare.admin.MapEditorPackets.registerData();
            // тайлы динамической карты (mapTile): отвечает только на запросы клиентов с включённой картой
            com.pigeostudios.pwp.warfare.server.map.MapTileService.register();
        });
    }

    private void clientSetup(FMLClientSetupEvent event) {}

    @SubscribeEvent
    public void onServerStarting(ServerStartingEvent event) {
        LOGGER.info("PWP Warfare Server starting...");
        // этап 5: настройки лобби (файл) вливаются в map_config до применения; предпрогрев — ждём их
        com.pigeostudios.pwp.warfare.server.LobbyHandoff.beforeApply();
        applyMapConfig(event.getServer().overworld());
        MatchConfigLoader.load(event.getServer().overworld());
        // этап 3: правка «на этот матч» (SavedData) или последняя версия «навсегда» из БД (асинхронно)
        com.pigeostudios.pwp.warfare.server.map.MapLayoutService.onServerStarted(
                event.getServer().overworld());
    }

    @SubscribeEvent
    public void onRegisterCommands(RegisterCommandsEvent event) {
        ModCommands.register(event.getDispatcher());
        com.pigeostudios.pwp.warfare.command.BotCommands.register(event.getDispatcher());
    }

    /** map_config матча: {@code <level-name>/map_config.json} → {@code world/} → корень; null — нет. */
    public static Path resolveMapConfigPath() {
        String levelName = "world";
        try {
            Path propsPath = Path.of("server.properties");
            if (Files.exists(propsPath)) {
                for (String line : Files.readAllLines(propsPath)) {
                    if (line.startsWith("level-name=")) {
                        levelName = line.substring("level-name=".length()).trim();
                        break;
                    }
                }
            }
        } catch (IOException ignored) {
            LOGGER.warn("WarfareMod.applyMapConfig: исключение", ignored);
        }

        Path configPath = Path.of(levelName, "map_config.json");
        if (!Files.exists(configPath)) {
            configPath = Path.of("world", "map_config.json");
        }
        if (!Files.exists(configPath)) {
            configPath = Path.of("map_config.json");
        }
        return Files.exists(configPath) ? configPath : null;
    }

    /**
     * RAAS: перестроить цепочку точек матча ({@link com.pigeostudios.pwp.warfare.match.RaasChain}) — выбранные
     * точки получают приоритеты BLUE 1..N / RED N..1, остальные в этом матче не участвуют. Мейны — спавны команд.
     */
    static void applyRaasChain(WarfareWorldData data) {
        var points = data.match.capturePoints;
        if (points.size() < 2) return;
        var blue = data.match.blueSpawns.values().stream().findFirst().orElse(null);
        var red = data.match.redSpawns.values().stream().findFirst().orElse(null);
        if (blue == null || red == null) {
            LOGGER.warn("RAAS: нет спавнов мейнов — цепочка как в AAS");
            return;
        }
        java.util.List<com.pigeostudios.pwp.warfare.match.RaasChain.Point> pts = new java.util.ArrayList<>();
        for (int i = 0; i < points.size(); i++) {
            var c = points.get(i).area.getCenter();
            pts.add(new com.pigeostudios.pwp.warfare.match.RaasChain.Point(i, c.x, c.z));
        }
        var chain = com.pigeostudios.pwp.warfare.match.RaasChain.build(
                pts,
                new double[] {blue.getX(), blue.getZ()},
                new double[] {red.getX(), red.getZ()},
                com.pigeostudios.pwp.warfare.match.RaasChain.DEFAULT_LAYERS,
                new java.util.Random());
        java.util.List<WarfareWorldData.CapturePoint> picked = new java.util.ArrayList<>();
        for (int i = 0; i < chain.size(); i++) {
            WarfareWorldData.CapturePoint cp = points.get(chain.get(i));
            cp.bluePriority = i + 1;
            cp.redPriority = chain.size() - i;
            picked.add(cp);
        }
        points.clear();
        points.addAll(picked);
        LOGGER.info("RAAS: цепочка {}", picked.stream().map(p -> p.name).toList());
    }

    public static void applyMapConfig(ServerLevel level) {
        WarfareWorldData data = WarfareWorldData.get(level);
        if (data.match.configApplied) return;

        Path configPath = resolveMapConfigPath();
        if (configPath == null) {
            LOGGER.warn("map_config.json not found, skipping config apply");
            return;
        }

        try {
            String content = Files.readString(configPath);
            Gson gson = new Gson();
            JsonObject fileRoot = gson.fromJson(content, JsonObject.class);
            // своя раскладка режима (modes.<режим>: мейны «Плацдарм» рядом с участком) — поверх раскладки карты
            JsonObject root = com.pigeostudios.pwp.warfare.layout.ModeLayout.apply(fileRoot);
            boolean modeLayout = com.pigeostudios.pwp.warfare.layout.ModeLayout.hasOwnLayout(fileRoot);
            MapLayoutState.setModeLayout(modeLayout);
            if (modeLayout) LOGGER.info("[MapLayout] mode {} has its own layout (modes section)", root.get("mode"));

            if (root.has("teams")) {
                JsonObject teams = root.getAsJsonObject("teams");
                if (teams.has("BLUE")) {
                    JsonObject blue = teams.getAsJsonObject("BLUE");
                    data.match.blueFaction = blue.get("faction").getAsString();
                    data.match.blueTickets = blue.get("tickets").getAsInt();
                    // дивизия (этап 6 ROADMAP): нет ключа — авто-выбор под режим и карту
                    data.match.blueDivision =
                            blue.has("division") ? blue.get("division").getAsString() : "";
                }
                if (teams.has("RED")) {
                    JsonObject red = teams.getAsJsonObject("RED");
                    data.match.redFaction = red.get("faction").getAsString();
                    data.match.redTickets = red.get("tickets").getAsInt();
                    data.match.redDivision =
                            red.has("division") ? red.get("division").getAsString() : "";
                }
            }

            if (root.has("settings")) {
                JsonObject settings = root.getAsJsonObject("settings");
                if (settings.has("respawnTimer"))
                    data.match.respawnTimer = settings.get("respawnTimer").getAsInt();
                if (settings.has("deathTicketCost"))
                    data.match.deathTicketCost = settings.get("deathTicketCost").getAsInt();
            }

            // Раскладка (точки, мейны, спавны, техника, граница, режим) — через чистую модель: кодек + авто-вывод
            // незаданного (явное в конфиге приоритетнее) + валидатор (пока только лог, старт не блокируется)
            MapLayoutCodec.Parsed parsed = MapLayoutCodec.read(root);
            LayoutDerive.Resolved resolved = LayoutDerive.resolve(parsed.layout());
            MapLayout layout = resolved.layout();
            List<Issue> issues = new ArrayList<>(parsed.issues());
            issues.addAll(resolved.notes());
            issues.addAll(LayoutValidator.validate(layout));
            MapLayoutState.set(layout, issues, configPath.toString());
            MapLayoutState.setExplicit(parsed.layout());
            MapLayoutState.log("map_config load");

            Border border = layout.border();
            if (border != null) {
                if (border.centerX() != null) data.match.mapCenterX = border.centerX();
                if (border.centerZ() != null) data.match.mapCenterZ = border.centerZ();
                if (border.sizeBlocks() != null) data.match.mapSizeBlocks = border.sizeBlocks();
                level.getWorldBorder().setCenter(data.match.mapCenterX, data.match.mapCenterZ);
                level.getWorldBorder().setSize(data.match.mapSizeBlocks);
            }

            if (root.has("image")) {
                data.match.currentMapImage = root.get("image").getAsString();
            }

            if (root.has("mainZones")) {
                data.structures.mainZones.clear();
                for (MapLayout.MainZoneDef zone : layout.mainZones()) {
                    data.structures.mainZones.add(
                            new WarfareWorldData.MainProtectionZone(zone.team(), zone.effShape(), aabb(zone.box())));
                }
            }

            warnLegacyKeys(root, configPath.toString());

            // Точки захвата: единый источник — map_config (паттерн или capturePoints). SavedData — лишь копия на
            // время матча; applyMapConfig идёт на каждом старте сервера (configApplied в NBT не пишется).
            boolean pointsFromConfig = false;
            if (layout.patternIndex() >= 0) {
                int patternIdx = layout.patternIndex();
                JsonObject chosen = root.getAsJsonArray("capturePointPatterns")
                        .get(patternIdx)
                        .getAsJsonObject();
                String patternName = chosen.has("name") ? chosen.get("name").getAsString() : "Pattern " + patternIdx;
                data.match.capturePoints.clear();
                for (MapLayout.CapturePointDef p : layout.points()) {
                    data.match.capturePoints.add(toCapturePoint(p));
                }
                pointsFromConfig = true;
                LOGGER.info(
                        "Loaded capture point pattern: {} ({} points)", patternName, data.match.capturePoints.size());
            } else if (root.has("capturePointPatterns") && root.has("capturePointPatternIndex")) {
                LOGGER.warn(
                        "Invalid capture point pattern index {}, falling back to default",
                        root.get("capturePointPatternIndex"));
            }

            if (!pointsFromConfig && !layout.points().isEmpty()) {
                int fromWorld = data.match.capturePoints.size();
                data.match.capturePoints.clear();
                for (MapLayout.CapturePointDef p : layout.points()) {
                    data.match.capturePoints.add(toCapturePoint(p));
                }
                pointsFromConfig = true;
                LOGGER.info(
                        "Capture points from map_config: {} (replaced {} from world SavedData)",
                        data.match.capturePoints.size(),
                        fromWorld);
            }

            if (!pointsFromConfig && !data.match.capturePoints.isEmpty()) {
                // В конфиге точек нет, в мире есть — не теряем: оставляем мировые и просим перенести в map_config
                LOGGER.warn(
                        "map_config {} has no capturePoints; keeping {} capture points from world SavedData —"
                                + " move them into map_config (single source of truth)",
                        configPath,
                        data.match.capturePoints.size());
            }

            // Спавн мейна: teams.*.spawn, иначе выведен из центра мейн-зоны; без Y — на поверхности (spawnPos)
            for (Team team : Team.values()) {
                MapLayout.TeamSpawn spawn = layout.spawn(team);
                if (spawn == null) continue;
                BlockPos pos = spawnPos(level, spawn);
                if (team == Team.BLUE) {
                    data.match.blueSpawns.put(spawn.effDimension(), pos);
                } else {
                    data.match.redSpawns.put(spawn.effDimension(), pos);
                }
            }

            // предпрогрев (этап 5): фракции ещё не выбраны — киты/технику грузим после настроек лобби
            boolean awaitingLobby = com.pigeostudios.pwp.warfare.server.LobbyHandoff.isAwaitingSettings();
            if (awaitingLobby) {
                LOGGER.info("Lobby prewarm: kits/vehicles and waiting phase deferred until lobby settings arrive");
            } else if (com.pwp.api.core.CoreApi.isConfigured()) {
                // Киты и пулы техники — из API асинхронно; применяются на главном потоке,
                // задолго до конца фазы ожидания (300 с)
                FactionDataLoader.start(level, data);
            } else {
                LOGGER.info("Core API not available, using NBT-based kits/vehicles");
            }

            for (MapLayout.VehicleSlot slot : layout.vehicleSlots()) {
                data.addConfigVehicleSpawner(slot);
            }

            if (data.match.hideDeathMessages) {
                level.getGameRules()
                        .getRule(net.minecraft.world.level.GameRules.RULE_SHOWDEATHMESSAGES)
                        .set(false, level.getServer());
            }
            if (data.match.disableNaturalRegen) {
                level.getGameRules()
                        .getRule(net.minecraft.world.level.GameRules.RULE_NATURAL_REGENERATION)
                        .set(false, level.getServer());
            }
            if (data.match.disableBlockDrops) {
                level.getGameRules()
                        .getRule(net.minecraft.world.level.GameRules.RULE_DOBLOCKDROPS)
                        .set(false, level.getServer());
            }
            if (data.match.disableEntityDrops) {
                level.getGameRules()
                        .getRule(net.minecraft.world.level.GameRules.RULE_DOENTITYDROPS)
                        .set(false, level.getServer());
                level.getGameRules()
                        .getRule(net.minecraft.world.level.GameRules.RULE_DOMOBLOOT)
                        .set(false, level.getServer());
            }
            if (data.match.disableFireSpread) {
                level.getGameRules()
                        .getRule(net.minecraft.world.level.GameRules.RULE_DOFIRETICK)
                        .set(false, level.getServer());
            }
            if (data.match.disableWeatherCycle) {
                level.getGameRules()
                        .getRule(net.minecraft.world.level.GameRules.RULE_DAYLIGHT)
                        .set(false, level.getServer());
                level.getGameRules()
                        .getRule(net.minecraft.world.level.GameRules.RULE_WEATHER_CYCLE)
                        .set(false, level.getServer());
            }

            data.match.configApplied = true;
            data.setDirty();
            LOGGER.info(
                    "Map config applied successfully for map: {}",
                    root.get("name").getAsString());

            // INVASION mode: set all points to defender, adjust tickets
            String mode = layout.effectiveMode();
            data.match.gameMode = mode;
            // слой (время, погода, туман, ПНВ) — пишет лобби в map_config.layer (docs/LAYERS_PLAN.md)
            com.pigeostudios.pwp.warfare.server.LayerSkyService.apply(level, root);
            // RAAS (этап 15): цепочка точек на этот матч — по одной из каждого слоя между мейнами
            // Точки только из map_config: RAAS вырезает невыбранные, а точки из SavedData мира потерялись бы навсегда
            if (com.pwp.api.match.GameModes.isRaas(mode)) {
                if (pointsFromConfig) applyRaasChain(data);
                else LOGGER.warn("RAAS: точки не из map_config — цепочка как в AAS (перенесите точки в map_config)");
            }
            // «Стрельбище» (этап 15) и «Разминка»: без счёта — тикеты не кончаются, смерть бесплатна, быстрый респаун
            if (com.pwp.api.match.GameModes.isUnscored(mode)) {
                data.match.blueTickets = com.pwp.api.match.GameModes.UNLIMITED_TICKETS;
                data.match.redTickets = com.pwp.api.match.GameModes.UNLIMITED_TICKETS;
                data.match.deathTicketCost = 0;
                data.match.respawnTimer = com.pwp.api.match.GameModes.isWarmup(mode)
                        ? com.pwp.api.match.GameModes.WARMUP_RESPAWN_SECONDS
                        : com.pwp.api.match.GameModes.TRAINING_RESPAWN_SECONDS;
            }
            if (mode.equals("invasion") && !data.match.capturePoints.isEmpty()) {
                String defender = root.has("invasionDefender")
                        ? root.get("invasionDefender").getAsString()
                        : "RED";
                data.match.invasionDefender = defender;
                for (WarfareWorldData.CapturePoint cp : data.match.capturePoints) {
                    cp.owner = defender;
                    cp.progress = 1.0F;
                    cp.capturingTeam = "NONE";
                    cp.invLocked = false;
                }
                if (root.has("modes")) {
                    JsonObject modes = root.getAsJsonObject("modes");
                    if (modes.has("invasion")) {
                        JsonObject inv = modes.getAsJsonObject("invasion");
                        if (inv.has("captureBonus")) {
                            data.match.invasionCaptureBonus =
                                    inv.get("captureBonus").getAsInt();
                        }
                        if (inv.has("setupPhaseSeconds")) {
                            data.match.invasionSetupTimer =
                                    inv.get("setupPhaseSeconds").getAsInt();
                        }
                    }
                }
                LOGGER.info(
                        "INVASION mode: defender={}, captureBonus={}, setupTimer={}s",
                        defender,
                        data.match.invasionCaptureBonus,
                        data.match.invasionSetupTimer);
            }

            if (awaitingLobby) {
                // предпрогрев: ожидание (таймер 300 с, техника) начнётся при живом повторном применении
                data.setDirty();
                return;
            }
            // Фаза ожидания (стейджинг, этап 4): таймер + голосование «готовы» сразу (решение 4)
            data.match.waitingActive = true;
            // предстарт по размеру слоя, как в Squad: малый режим — своё время (SmallModeRules)
            data.match.waitingTimer = com.pigeostudios.pwp.warfare.match.SmallModeRules.waitingSeconds(
                    mode, WarfareConfig.WAITING_PHASE_SECONDS.get(), WarfareConfig.WAITING_PHASE_SECONDS_SMALL.get());
            data.match.voteActive = true;
            data.match.voteTimer = data.match.waitingTimer;
            data.match.blueReady = false;
            data.match.redReady = false;
            data.match.votes.clear();
            // маркеры/пути прошлого матча стираются здесь, а не на GO (решение 2: план стейджинга живёт весь матч)
            com.pigeostudios.pwp.warfare.server.MarkerManager.clearAll();
            data.markers.savedMarkers.clear();
            data.markers.savedPaths.clear();
            // техника — с начала ожидания (решение 8; выезд из мейна до GO закрыт удержанием)
            com.pigeostudios.pwp.warfare.staging.StagingService.onWaitingStart(level, data);
            data.setDirty();
            PacketHandler.sendToAllClients(level, data);
            com.pigeostudios.pwp.warfare.staging.StagingPackets.broadcastState(level, data);
        } catch (IOException e) {
            LOGGER.error("Failed to read map_config.json", e);
        }
    }

    /**
     * Позиция спавна мейна. Y задан — как в map_config; не задан (спавн режима «Плацдарм», выведенный из мейна) — первый
     * свободный блок над поверхностью (чанк грузится сразу; без мира — {@link MapLayout.TeamSpawn#DEFAULT_Y}).
     */
    public static BlockPos spawnPos(ServerLevel level, MapLayout.TeamSpawn spawn) {
        if (spawn.y() != null) return new BlockPos(spawn.x(), spawn.y(), spawn.z());
        ServerLevel target = level;
        net.minecraft.resources.ResourceLocation dim =
                net.minecraft.resources.ResourceLocation.tryParse(spawn.effDimension());
        if (dim != null && level.getServer() != null) {
            ServerLevel l = level.getServer()
                    .getLevel(net.minecraft.resources.ResourceKey.create(
                            net.minecraft.core.registries.Registries.DIMENSION, dim));
            if (l != null) target = l;
        }
        target.getChunk(spawn.x() >> 4, spawn.z() >> 4);
        int y = target.getHeight(
                net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, spawn.x(), spawn.z());
        if (y <= target.getMinBuildHeight()) y = MapLayout.TeamSpawn.DEFAULT_Y;
        return new BlockPos(spawn.x(), y, spawn.z());
    }

    /** Устаревшие ключи map_config ({@link MapConfigLegacy}) — WARN один раз за запуск сервера. */
    private static void warnLegacyKeys(JsonObject root, String source) {
        if (!LEGACY_WARNED.compareAndSet(false, true)) return;
        var settingsKeys = root.has("settings") && root.get("settings").isJsonObject()
                ? root.getAsJsonObject("settings").keySet()
                : java.util.Set.<String>of();
        var keys = MapConfigLegacy.ignoredKeys(root.keySet(), settingsKeys);
        if (!keys.isEmpty()) LOGGER.warn(MapConfigLegacy.warning(source, keys));
    }

    /** Точка из раскладки → состояние матча. Приоритет, который не удалось вывести, — прежний дефолт 10. */
    public static WarfareWorldData.CapturePoint toCapturePoint(MapLayout.CapturePointDef p) {
        int legacy = MapLayout.CapturePointDef.LEGACY_DEFAULT_PRIORITY;
        return new WarfareWorldData.CapturePoint(
                p.name(),
                aabb(p.box()),
                p.bluePriority() != null ? p.bluePriority() : legacy,
                p.redPriority() != null ? p.redPriority() : legacy,
                p.effCaptureTimeMinutes(),
                p.effTicketPenalty(),
                p.effCaptureDeduction(),
                p.effShape(),
                p.effLockDurationMinutes(),
                p.effGainNeutralizeTickets(),
                p.effGainCaptureTickets());
    }

    /** Бокс как его строил прежний парсер: углы pos1/pos2 как есть (AABB сам нормализует min/max). */
    public static AABB aabb(Box b) {
        return new AABB(
                b.pos1().x(),
                b.pos1().y(),
                b.pos1().z(),
                b.pos2().x(),
                b.pos2().y(),
                b.pos2().z());
    }
}
