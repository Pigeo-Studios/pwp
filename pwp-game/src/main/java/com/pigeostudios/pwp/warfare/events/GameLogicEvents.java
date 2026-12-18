package com.pigeostudios.pwp.warfare.events;

import static com.pigeostudios.pwp.warfare.events.PlayerItemEvents.*;
import static com.pigeostudios.pwp.warfare.events.PlayerLifecycleEvents.*;
import static com.pigeostudios.pwp.warfare.events.VehicleLossEvents.*;

import com.pigeostudios.pwp.warfare.block.GameStartTriggerBlock;
import com.pigeostudios.pwp.warfare.block.HubBlockEntity;
import com.pigeostudios.pwp.warfare.block.ModBlocks;
import com.pigeostudios.pwp.warfare.block.RallyPointBlock;
import com.pigeostudios.pwp.warfare.block.RallyPointBlockEntity;
import com.pigeostudios.pwp.warfare.block.VehicleSpawnerBlockEntity;
import com.pigeostudios.pwp.warfare.config.WarfareConfig;
import com.pigeostudios.pwp.warfare.data.state.WarfareData;
import com.pigeostudios.pwp.warfare.data.state.WarfareKeys;
import com.pigeostudios.pwp.warfare.match.CaptureLogic;
import com.pigeostudios.pwp.warfare.match.CaptureRules;
import com.pigeostudios.pwp.warfare.network.MapPlayerInfo;
import com.pigeostudios.pwp.warfare.network.PacketCaptureNotification;
import com.pigeostudios.pwp.warfare.network.PacketHandler;
import com.pigeostudios.pwp.warfare.network.PacketOpenVictoryScreen;
import com.pigeostudios.pwp.warfare.network.PacketSyncPoint;
import com.pigeostudios.pwp.warfare.network.ResupplyHandler;
import com.pigeostudios.pwp.warfare.sound.ModSounds;
import com.pigeostudios.pwp.warfare.staging.StagingPackets;
import com.pigeostudios.pwp.warfare.staging.StagingService;
import com.pigeostudios.pwp.warfare.stats.MatchStatsTracker;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.api.time.GameClock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Set;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;
import net.minecraftforge.event.TickEvent.LevelTickEvent;
import net.minecraftforge.event.TickEvent.Phase;
import net.minecraftforge.event.TickEvent.ServerTickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber.Bus;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.server.ServerLifecycleHooks;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@EventBusSubscriber(modid = "pwpwarfare", bus = Bus.FORGE)
// Основной обработчик игровой логики
// Управляет захватом точек, тикетами, возрождением, защитными зонами и артиллерией
public class GameLogicEvents {
    // CLEANUP: записей не добавляется нигде (только ResupplyHandler делает remove) — остаток старого механизма, не
    // растёт
    public static final Map<UUID, Map<Integer, CompoundTag>> PERSISTENT_NBT_STORAGE = new HashMap<>();
    static final Map<String, Boolean> lastBlueBlockedMap = new HashMap<>();
    static final Map<String, Boolean> lastRedBlockedMap = new HashMap<>();
    // убыль тикетов, ушедшая клиентам последней (по измерению): SyncGameData — только при смене, не каждую секунду
    static final Map<String, Boolean> lastBlueBleedMap = new HashMap<>();
    static final Map<String, Boolean> lastRedBleedMap = new HashMap<>();
    static final Logger LOGGER = LoggerFactory.getLogger(GameLogicEvents.class);

    /** Матч окончен и сервер уходит в лобби (экран победы) — админ-рестарт в это время запрещён. */
    public static boolean returningToLobby() {
        return com.pigeostudios.pwp.warfare.server.MatchShutdown.returningToLobby();
    }

    /** Запуск обратного отсчёта без force (автоматические пути: конец ожидания, голосование «готовы»). */
    public static com.pigeostudios.pwp.warfare.layout.StartGate.Decision startGameCountdown(ServerLevel level) {
        return startGameCountdown(level, false);
    }

    /**
     * Запуск обратного отсчёта перед началом игры — ЕДИНСТВЕННАЯ точка старта (панель, команда, автостарт).
     * ERROR валидатора раскладки блокируют старт (флаг {@code blockStartOnLayoutErrors}, по умолчанию вкл.),
     * если не {@code force}. Заблокировано — ничего не меняется, админам онлайн уходит сообщение.
     */
    public static com.pigeostudios.pwp.warfare.layout.StartGate.Decision startGameCountdown(
            ServerLevel level, boolean force) {
        WarfareWorldData data = WarfareWorldData.get(level);
        com.pigeostudios.pwp.warfare.config.MapLayoutState.log("match start");
        var decision = com.pigeostudios.pwp.warfare.admin.MatchAdmin.gate(force);
        if (decision.blocked()) {
            com.pigeostudios.pwp.warfare.admin.MatchAdmin.notifyBlocked(level, decision);
            return decision;
        }
        if (decision.forced()) {
            LOGGER.warn(
                    "[MapLayout] Старт матча ПРИНУДИТЕЛЬНО (force) при {} ошибках раскладки",
                    decision.errors().size());
        }
        data.match.waitingActive = false;
        // голосование «готовы» живёт только до старта (иначе панель висела бы весь матч после «пропустить ожидание»)
        data.match.voteActive = false;
        data.match.countdownTicks = 100;
        data.match.countdownActive = true;
        data.setDirty();
        return decision;
    }

    public static void cancelCountdown(ServerLevel level) {
        WarfareWorldData data = WarfareWorldData.get(level);
        data.match.countdownActive = false;
        data.match.countdownTicks = 0;
        data.setDirty();
    }

    public static void cancelCountdown() {}

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent event) {
        // SyncGameData, помеченный между тиками (пакеты игроков) или после этого обработчика, — в начале тика
        if (event.phase == Phase.START) MatchSyncBatch.flush();
        if (event.phase == Phase.END) {
            MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
            if (server != null) {
                long globalTick = GameClock.serverTicks(server);

                for (ServerLevel level : server.getAllLevels()) {
                    WarfareWorldData data = WarfareWorldData.get(level);
                    com.pigeostudios.pwp.warfare.match.MainZoneGuard.tick(level, data);
                    boolean blueIsBleeding = false;
                    boolean redIsBleeding = false;
                    // тикеты сняты убылью в этом тике — клиенту нужен синк (раньше его давала рассылка каждую секунду)
                    boolean bleedTicked = false;
                    if (data.match.isPaused) {
                        syncWhilePaused(level, data, globalTick);
                        continue;
                    }
                    if (data.squadRegistry.blueCmdVoteActive) {
                        data.squadRegistry.blueCmdVoteTimer--;
                        checkCmdVoteStatus(level, server, data, "BLUE");
                    }

                    if (data.squadRegistry.redCmdVoteActive) {
                        data.squadRegistry.redCmdVoteTimer--;
                        checkCmdVoteStatus(level, server, data, "RED");
                    }

                    if (!data.match.isGameStarted && globalTick % 20 == 0) {
                        com.pigeostudios.pwp.warfare.server.DivisionVoteService.tick(level, data);
                    }

                    if (data.match.waitingActive) {
                        if (globalTick % 20 == 0 && data.match.waitingTimer > 0) {
                            data.match.waitingTimer--;
                            data.setDirty();
                            int secs = data.match.waitingTimer;
                            // вместо ванильного титра — плашка «ПОДГОТОВКА · М:СС» на клиенте (этап 4)
                            StagingPackets.broadcastState(level, data);
                            StagingService.tickVehicles(level, data);
                            if (secs == 300 || secs == 240 || secs == 180 || secs == 120) {
                                level.playSound(
                                        null,
                                        new BlockPos(0, 100, 0),
                                        SoundEvents.NOTE_BLOCK_PLING.value(),
                                        SoundSource.MASTER,
                                        1.0F,
                                        1.0F);
                            }
                            if (secs == 60) {
                                level.playSound(
                                        null,
                                        new BlockPos(0, 100, 0),
                                        SoundEvents.NOTE_BLOCK_PLING.value(),
                                        SoundSource.MASTER,
                                        1.0F,
                                        2.0F);
                                broadcastTranslatable(level, "pwpwarfare.staging.one_minute", ChatFormatting.GOLD);
                            }
                            if (secs == 30) {
                                level.playSound(
                                        null,
                                        new BlockPos(0, 100, 0),
                                        SoundEvents.NOTE_BLOCK_PLING.value(),
                                        SoundSource.MASTER,
                                        1.0F,
                                        2.0F);
                                broadcastTranslatable(level, "pwpwarfare.staging.thirty_seconds", ChatFormatting.GOLD);
                            }
                            if (secs <= 10 && secs > 0) {
                                level.playSound(
                                        null,
                                        new BlockPos(0, 100, 0),
                                        SoundEvents.NOTE_BLOCK_HAT.value(),
                                        SoundSource.MASTER,
                                        1.0F,
                                        1.0F);
                            }
                        }
                        if (data.match.waitingTimer <= 0) {
                            data.match.waitingActive = false;
                            // голосование «готовы» живёт только в ожидании
                            data.match.voteActive = false;
                            data.setDirty();
                            // старт может заблокировать валидатор раскладки — «Игра начинается» только при успехе
                            if (!startGameCountdown(level).blocked()) {
                                broadcastTranslatable(level, "pwpwarfare.staging.starting", ChatFormatting.GREEN);
                            }
                            StagingPackets.broadcastState(level, data);
                            PacketHandler.sendToAllClients(level, data);
                        }
                    }

                    if (data.match.voteActive && !data.match.isGameStarted) {
                        // в ожидании голосование «готовы» идёт само (решение 4): таймер = таймер ожидания,
                        // по таймеру старт делает ветка ожидания, здесь — только досрочный старт
                        if (data.match.waitingActive) data.match.voteTimer = data.match.waitingTimer;
                        if (globalTick % 20 == 0 && data.match.voteTimer > 0) {
                            data.match.voteTimer--;
                            data.setDirty();
                            boolean bReady = isTeamReady(level, "Blue", data);
                            boolean rReady = isTeamReady(level, "Red", data);
                            if (bReady != data.match.blueReady
                                    || rReady != data.match.redReady
                                    || data.match.voteTimer % 5 == 0
                                    || data.match.voteTimer < 5) {
                                data.match.blueReady = bReady;
                                data.match.redReady = rReady;
                                PacketHandler.sendToAllClients(level, data);
                            }
                        }

                        // пустая команда не готова; одна команда стартует досрочно только в режимах без счёта
                        // (разминка/стрельбище) — ReadyRules
                        boolean allReady = earlyStartReady(level, data);
                        if (allReady || (!data.match.waitingActive && data.match.voteTimer <= 0)) {
                            data.match.voteActive = false;
                            data.setDirty();
                            if (!startGameCountdown(level).blocked() && allReady) {
                                broadcastTranslatable(level, "pwpwarfare.staging.all_ready", ChatFormatting.GREEN);
                            }
                            StagingPackets.broadcastState(level, data);
                            PacketHandler.sendToAllClients(level, data);
                        }
                    }

                    if (data.match.invasionSetupActive && globalTick % 20 == 0) {
                        data.match.invasionSetupTimer--;
                        data.setDirty();
                        sendSyncPacket(level, data);
                        int secs = data.match.invasionSetupTimer;
                        if (secs == 60) {
                            level.playSound(
                                    null,
                                    new BlockPos(0, 100, 0),
                                    SoundEvents.NOTE_BLOCK_PLING.value(),
                                    SoundSource.MASTER,
                                    1.0F,
                                    2.0F);
                            broadcastMessage(
                                    level,
                                    Component.translatable("pwpwarfare.msg.invasion.setup_1min"),
                                    ChatFormatting.GOLD);
                        }
                        if (secs == 30) {
                            level.playSound(
                                    null,
                                    new BlockPos(0, 100, 0),
                                    SoundEvents.NOTE_BLOCK_PLING.value(),
                                    SoundSource.MASTER,
                                    1.0F,
                                    2.0F);
                            broadcastMessage(
                                    level,
                                    Component.translatable("pwpwarfare.msg.invasion.setup_30s"),
                                    ChatFormatting.GOLD);
                        }
                        if (secs <= 10 && secs > 0) {
                            level.playSound(
                                    null,
                                    new BlockPos(0, 100, 0),
                                    SoundEvents.NOTE_BLOCK_HAT.value(),
                                    SoundSource.MASTER,
                                    1.0F,
                                    1.0F);
                        }
                        if (secs <= 0) {
                            data.match.invasionSetupActive = false;
                            data.setDirty();
                            sendSyncPacket(level, data);
                            sendTitleToLevel(
                                    level,
                                    Component.translatable("pwpwarfare.msg.invasion.attack_title"),
                                    ChatFormatting.GREEN);
                            broadcastMessage(
                                    level,
                                    Component.translatable("pwpwarfare.msg.invasion.setup_over"),
                                    ChatFormatting.GREEN);
                        }
                    }

                    // каждый тик: остов SBW жив как сущность, а чанк под ним может выгрузиться раньше редкой проверки
                    VehicleLossEvents.settleWrecks(level, data);

                    // метки карты (игроки и техника): 5 раз в секунду, только сдвинувшиеся, ростер — при изменениях;
                    // кто кого видит — TeamVisibility через PacketHandler.viewerKey (MapSyncService)
                    if (globalTick % com.pigeostudios.pwp.warfare.map.MapSync.SEND_EVERY_TICKS == 0) {
                        if (com.pigeostudios.pwp.warfare.server.MapSyncService.tick(
                                level, data, buildPlayerInfo(level.players(), data))) {
                            // у машины появился сетевой id — клиенту нужен, чтобы рисовать загруженную по сущности
                            PacketHandler.sendToAllClients(level, data);
                        }
                    }

                    // закрепление и груз техники (координаты — MapSyncService, не через SyncGameData)
                    if (globalTick % 10 == 0) {
                        boolean needsSync = false;

                        for (WarfareWorldData.VehicleRecord record : data.vehicles.markedVehicles) {
                            Entity vEntity = level.getEntity(record.uuid);
                            if (vEntity != null && vEntity.isAlive()) {
                                com.pigeostudios.pwp.warfare.server.VehicleActionService.releaseOrphanClaim(
                                        data, vEntity);
                                int claim = WarfareData.of(vEntity).getInt(WarfareKeys.VEHICLE_CLAIM_SQUAD);
                                if (record.claimSquad != claim) {
                                    record.claimSquad = claim;
                                    needsSync = true;
                                }
                                boolean truck = com.pigeostudios.pwp.warfare.server.LogisticsService.isTruck(vEntity);
                                int cb =
                                        truck ? com.pigeostudios.pwp.warfare.server.LogisticsService.build(vEntity) : 0;
                                int ca = truck ? com.pigeostudios.pwp.warfare.server.LogisticsService.ammo(vEntity) : 0;
                                if (record.truck != truck || record.cargoBuild != cb || record.cargoAmmo != ca) {
                                    record.truck = truck;
                                    record.cargoBuild = cb;
                                    record.cargoAmmo = ca;
                                    needsSync = true;
                                }
                            }
                        }

                        if (needsSync) {
                            data.setDirty();
                            PacketHandler.sendToAllClients(level, data);
                        }
                    }

                    if (globalTick % 40 == 0) {
                        boolean changed = false;
                        Iterator<WarfareWorldData.VehicleRecord> it = data.vehicles.markedVehicles.iterator();

                        while (it.hasNext()) {
                            WarfareWorldData.VehicleRecord record = it.next();
                            Entity vEntity = level.getEntity(record.uuid);
                            if (vEntity != null && !vEntity.isAlive()) {
                                it.remove();
                                changed = true;
                            }
                        }

                        if (changed) {
                            data.setDirty();
                            PacketHandler.sendToAllClients(level, data);
                        }
                    }
                    if (globalTick % 200 == 0) {
                        long time = GameClock.worldTicks(level);
                        boolean removed = data.markers.activeMarkers.removeIf(mx -> time >= mx.expiryTick);
                        if (removed) {
                            data.setDirty();
                            PacketHandler.sendToAllClients(level, data);
                        }
                    }

                    // блокировку ралли врагами (раз в секунду) считает validateAndSync ниже — один обход на тик
                    // (раньше тот же обход шёл дважды, и первый — по ралли любого измерения)

                    if (globalTick % 400 == 0 && (Boolean) WarfareConfig.REQUIRE_OFFICER_FOR_SL.get()) {
                        // Как в Squad: лидер отряда — только с ролью лидера. Раньше лидеру без Офицера через 2 мин
                        // распускали отряд и стирали кит всем участникам (ловушка новичка: «БЫСТРО» → лидер со
                        // «Стрелком» → живой в мейне без оружия). Теперь роль лидера ставится ожидающей сама
                        // (SquadActions.onBecameLeader), а в главной базе выдаётся сразу; отряд не распускается.
                        for (WarfareWorldData.Squad squad : new ArrayList<>(data.squadRegistry.squads)) {
                            ServerPlayer leader = server.getPlayerList().getPlayerByName(squad.leader);
                            squad.slNoOfficerSince = -1L;
                            if (leader != null && !leader.isCreative()) {
                                com.pigeostudios.pwp.warfare.squad.SquadActions.onBecameLeader(leader, data);
                            }
                        }
                    }

                    long now = GameClock.worldTicks(level);
                    boolean squadsChanged = false;

                    for (WarfareWorldData.Squad squad : data.squadRegistry.squads) {
                        if (squad.rallyPos != null && squad.rallyExpiryTick != -1L && now >= squad.rallyExpiryTick) {
                            if (level.isLoaded(squad.rallyPos)) {
                                if (level.getBlockEntity(squad.rallyPos) instanceof RallyPointBlockEntity rbe) {
                                    rbe.isDecay = true;
                                }

                                level.removeBlock(squad.rallyPos, false);
                            }

                            data.structures.blueRallies.remove(squad.rallyPos);
                            data.structures.redRallies.remove(squad.rallyPos);
                            squad.rallyPos = null;
                            squad.rallyExpiryTick = -1L;
                            squadsChanged = true;
                        }
                    }

                    if (squadsChanged) {
                        data.setDirty();
                        PacketHandler.syncSquadsAll(data.squadRegistry.squads);
                    }

                    if (globalTick % 200 == 0) {
                        long currentTick = GameClock.worldTicks(level);
                        boolean anyMarkerRemoved = false;

                        for (WarfareWorldData.Squad squad : data.squadRegistry.squads) {
                            // приказы лидера и звеньев гаснут одинаково (раньше звенья висели вечно)
                            if (squad.marker != null && currentTick >= squad.marker.expiryTick) {
                                squad.marker = null;
                                anyMarkerRemoved = true;
                            }
                            if (squad.bravoMarker != null && currentTick >= squad.bravoMarker.expiryTick) {
                                squad.bravoMarker = null;
                                anyMarkerRemoved = true;
                            }
                            if (squad.charlieMarker != null && currentTick >= squad.charlieMarker.expiryTick) {
                                squad.charlieMarker = null;
                                anyMarkerRemoved = true;
                            }
                        }

                        if (anyMarkerRemoved) {
                            data.setDirty();
                            PacketHandler.syncSquadsAll(data.squadRegistry.squads);
                        }
                    }

                    if (data.match.isGameStarted && globalTick % 20 == 0) {
                        // Доустановка спавнеров техники, чей чанк не был загружен на старте матча
                        data.retryPendingVehicleSpawners(level);
                    }

                    if (data.match.isGameStarted && globalTick % 100 == 0) {
                        if (data.match.disableHunger) {
                            for (ServerPlayer p : level.players()) {
                                p.getFoodData().setFoodLevel(20);
                                p.getFoodData().setSaturation(20.0F);
                            }
                        }
                    }

                    if (data.match.countdownActive) {
                        if (data.match.countdownTicks > 0) {
                            if (data.match.countdownTicks % 20 == 0) {
                                int seconds = data.match.countdownTicks / 20;
                                StagingPackets.broadcastState(level, data);
                                sendTitleToLevel(
                                        level, Component.literal(String.valueOf(seconds)), ChatFormatting.YELLOW);
                                level.playSound(
                                        null,
                                        new BlockPos(0, 100, 0),
                                        (SoundEvent) SoundEvents.NOTE_BLOCK_HAT.value(),
                                        SoundSource.MASTER,
                                        1.0F,
                                        1.0F);
                            }

                            data.match.countdownTicks--;
                            data.setDirty();
                        } else {
                            data.match.countdownActive = false;
                            // Маркеры и пути стейджинга НЕ стираются на GO (решение 2) — чистка в начале
                            // ожидания нового матча (WarfareMod, вместе со сбросом голосов)
                            data.match.isGameStarted = true;
                            // степень победы — доля от тикетов на GO (VictoryDegree)
                            data.match.blueStartTickets = data.match.blueTickets;
                            data.match.redStartTickets = data.match.redTickets;

                            if ("invasion".equals(data.match.gameMode)) {
                                data.match.invasionSetupActive = true;
                            }
                            // заставка «кто против кого» с басовым ударом вместо /title «В бой!»
                            // (Invasion — со строкой «Подготовка обороны»)
                            com.pigeostudios.pwp.warfare.server.MatchIntroService.send(level, data);
                            data.match.blueArtRequests.clear();
                            data.match.redArtRequests.clear();
                            com.pigeostudios.pwp.warfare.server.SupportRequestService.reset();
                            com.pigeostudios.pwp.warfare.server.CommanderAbilities.onBattleStart(
                                    level.getServer(), data.match.gameMode);
                            if (com.pwp.api.match.GameModes.isWarmup(data.match.gameMode)) {
                                // новичку сразу ясно, что это не настоящий бой и когда он начнётся
                                broadcastMessage(
                                        level,
                                        Component.translatable(
                                                "pwpwarfare.match.warmup_info",
                                                com.pwp.api.match.Seeding.WARMUP_BELOW,
                                                com.pwp.api.match.WarmupCountdown.MINUTES),
                                        ChatFormatting.GOLD);
                            }

                            data.setDirty();

                            Scoreboard scoreboard = level.getScoreboard();
                            PlayerTeam blueTeam = scoreboard.getPlayerTeam("Blue");
                            PlayerTeam redTeam = scoreboard.getPlayerTeam("Red");
                            if (blueTeam != null) blueTeam.setAllowFriendlyFire(true);
                            if (redTeam != null) redTeam.setAllowFriendlyFire(true);
                            // ники над головой (этап 12): врагу — никогда (ванильные ники видны сквозь стены —
                            // бесплатный wallhack), своим — да; hideNametags — никому
                            PlayerTeam.Visibility tags = data.match.hideNametags
                                    ? PlayerTeam.Visibility.NEVER
                                    : PlayerTeam.Visibility.HIDE_FOR_OTHER_TEAMS;
                            if (blueTeam != null) blueTeam.setNameTagVisibility(tags);
                            if (redTeam != null) redTeam.setNameTagVisibility(tags);
                            if (data.match.disableHunger) {
                                for (ServerPlayer p : level.players()) {
                                    p.getFoodData().setFoodLevel(20);
                                    p.getFoodData().setSaturation(20.0F);
                                }
                            }
                            sendSyncPacket(level, data);

                            MatchStatsTracker.get()
                                    .startMatch(
                                            data.match.currentMapImage,
                                            data.match.gameMode != null ? data.match.gameMode : "AAS");

                            for (ServerPlayer p : level.players()) {
                                // кит на GO выдаётся всем, и атакующим в подготовке (как в Squad)
                                {
                                    String pending = WarfareData.of(p).getString(WarfareKeys.PENDING_KIT);
                                    String current = WarfareData.of(p).getString(WarfareKeys.CURRENT_KIT);
                                    String kitToApply = !pending.isEmpty() ? pending : current;
                                    if (kitToApply != null
                                            && !kitToApply.isEmpty()
                                            && !kitToApply.equals("Unassigned")) {
                                        ResupplyHandler.tryApplyPendingKit(p, data);
                                    }
                                }
                            }

                            for (BlockPos p : data.structures.triggerBlocks) {
                                if (level.isLoaded(p)) {
                                    BlockState st = level.getBlockState(p);
                                    if (st.is((Block) ModBlocks.GAME_START_TRIGGER.get())) {
                                        level.setBlock(
                                                p, (BlockState) st.setValue(GameStartTriggerBlock.POWERED, true), 3);
                                        level.scheduleTick(p, (Block) ModBlocks.GAME_START_TRIGGER.get(), 20);
                                    }
                                }
                            }

                            // техника стоит с начала ожидания (решение 8) — повторно не заполняем
                            StagingService.onGo(level, data);
                            StagingPackets.broadcastState(level, data);

                            sendSyncPacket(level, data);
                        }
                    }

                    if (data.match.isGameStarted && (Boolean) WarfareConfig.LOW_TICKETS_SIREN.get()) {
                        if (data.match.blueTickets <= 50 && data.match.blueTickets > 0 && !data.match.playedBlueSiren) {
                            playSirenForTeam(level, "Blue");
                            data.match.playedBlueSiren = true;
                            data.setDirty();
                        }

                        if (data.match.redTickets <= 50 && data.match.redTickets > 0 && !data.match.playedRedSiren) {
                            playSirenForTeam(level, "Red");
                            data.match.playedRedSiren = true;
                            data.setDirty();
                        }
                    }

                    boolean gameEnded = data.match.blueTickets <= 0 || data.match.redTickets <= 0;
                    if (data.match.isGameStarted
                            && !data.match.invasionSetupActive
                            && !gameEnded
                            && !data.match.capturePoints.isEmpty()) {
                        int totalPoints = data.match.capturePoints.size();
                        long blueOwned = data.match.capturePoints.stream()
                                .filter(p -> p.owner.equalsIgnoreCase("BLUE"))
                                .count();
                        long redOwned = data.match.capturePoints.stream()
                                .filter(p -> p.owner.equalsIgnoreCase("RED"))
                                .count();

                        // правило убыли — TicketBleed: «Плацдарм»/«Стычка» — больше точек у врага; AAS/RAAS — как
                        // раньше; Invasion, стрельбище, разминка — нет
                        var bleed = com.pigeostudios.pwp.warfare.match.TicketBleed.bleeding(
                                data.match.gameMode, (int) blueOwned, (int) redOwned, totalPoints);
                        blueIsBleeding = bleed == com.pigeostudios.pwp.warfare.match.TicketBleed.Side.BLUE;
                        redIsBleeding = bleed == com.pigeostudios.pwp.warfare.match.TicketBleed.Side.RED;
                        {
                            if (globalTick % 40 == 0) {
                                boolean changed = false;
                                if (blueIsBleeding) {
                                    data.match.blueTickets--;
                                    changed = true;
                                }

                                if (redIsBleeding) {
                                    data.match.redTickets--;
                                    changed = true;
                                }

                                if (changed) {
                                    bleedTicked = true;
                                    checkGameOver(level, data);
                                    data.setDirty();
                                }
                            }
                        }
                    }

                    if (globalTick % 20 == 0) {
                        validateAndSync(
                                level,
                                bleedTicked || PacketHandler.viewersChanged(level.players()),
                                blueIsBleeding,
                                redIsBleeding);
                    }

                    if (globalTick % com.pigeostudios.pwp.warfare.server.VehiclePadService.PERIOD == 0) {
                        // площадки техники (этап 16b): таймеры, «занято», выезд
                        com.pigeostudios.pwp.warfare.server.VehiclePadService.tick(level, data);
                    }

                    if (globalTick % 20 == 0 && data.match.isGameStarted) {
                        // брошенная техника → обратно в пул (как в Squad)
                        com.pigeostudios.pwp.warfare.server.VehicleAbandonService.tick(level, data);
                    }

                    if (globalTick % 20 == 0) {
                        // старые блоки-спавнеры (вне слотов карты); площадки обновляет VehiclePadService
                        for (WarfareWorldData.SpawnerInfo info : data.vehicles.spawnerInfos) {
                            if (data.vehicles.pads.containsKey(info.pos)) continue;
                            info.isAlive = data.vehicles.markedVehicles.stream()
                                    .anyMatch(v -> v.spawnerPos != null && v.spawnerPos.equals(info.pos));
                            // выгруженный чанк не грузить ради таймера (getBlockEntity загружает чанк синхронно)
                            if (level.isLoaded(info.pos)
                                    && level.getBlockEntity(info.pos) instanceof VehicleSpawnerBlockEntity spawner) {
                                info.targetSpawnTick = spawner.targetSpawnTick;
                                info.hasSpawnedOnce = spawner.hasSpawnedOnce;
                            }
                        }
                        // таймеры техники — только своей команде (наблюдателю — все); только сменившийся список
                        // (новому игроку, сменившему команду, — сразу)
                        PacketHandler.syncSpawnersIfChanged(level.players(), data.vehicles.spawnerInfos);
                    }

                    // запросы поддержки без ответа командира гаснут (SupportRequests, 60 с)
                    com.pigeostudios.pwp.warfare.server.SupportRequestService.tick(level, data);
                }
            }

            // возврат в лобби по таймеру + stop.signal от лобби (M5: server/MatchShutdown)
            com.pigeostudios.pwp.warfare.server.MatchShutdown.tick(server);
            // сторож: пустой/никем не занятый/слишком долгий матч не держит слот лобби (этап 4 ROADMAP)
            com.pigeostudios.pwp.warfare.server.MatchWatchdogTicker.tick(server);
            // кик за AFK (этап 10a, community.afkKickMinutes)
            com.pigeostudios.pwp.warfare.server.AfkTicker.tick(server);
            // один SyncGameData на измерение за тик (MatchSyncBatch)
            MatchSyncBatch.flush();
        }
    }

    /** [игроков, голосов «за»] команды в измерении матча. */
    static int[] teamVotes(ServerLevel level, String teamName, WarfareWorldData data) {
        int size = 0, yes = 0, bots = 0;
        for (ServerPlayer p : level.players()) {
            if (p.getTeam() == null || !p.getTeam().getName().equalsIgnoreCase(teamName)) continue;
            if (com.pwp.api.bot.Bots.isBot(p)) {
                bots++;
                continue;
            }
            size++;
            if (data.match.votes.getOrDefault(p.getUUID(), false)) yes++;
        }
        // болванчики не голосуют и живым не мешают; команда из одних болванчиков считается готовой
        if (size == 0 && bots > 0) return new int[] {bots, bots};
        return new int[] {size, yes};
    }

    /** Команда готова ({@link com.pigeostudios.pwp.warfare.match.ReadyRules#teamReady}): пустая — не готова. */
    static boolean isTeamReady(ServerLevel level, String teamName, WarfareWorldData data) {
        int[] v = teamVotes(level, teamName, data);
        return com.pigeostudios.pwp.warfare.match.ReadyRules.teamReady(
                v[0], v[1], (Integer) WarfareConfig.VOTE_REQUIRED_PERCENTAGE.get());
    }

    /** Досрочный старт ожидания по голосованию «готовы» ({@link com.pigeostudios.pwp.warfare.match.ReadyRules}). */
    static boolean earlyStartReady(ServerLevel level, WarfareWorldData data) {
        int[] b = teamVotes(level, "Blue", data);
        int[] r = teamVotes(level, "Red", data);
        return com.pigeostudios.pwp.warfare.match.ReadyRules.earlyStart(
                b[0],
                b[1],
                r[0],
                r[1],
                (Integer) WarfareConfig.VOTE_REQUIRED_PERCENTAGE.get(),
                com.pwp.api.match.GameModes.isUnscored(data.match.gameMode));
    }

    static List<MapPlayerInfo> buildPlayerInfo(List<ServerPlayer> players, WarfareWorldData data) {
        List<MapPlayerInfo> infoList = new ArrayList<>();
        if (players.isEmpty()) return infoList;

        // ник → первый отряд реестра, где он состоит (как прежний перебор отрядов с break): один проход вместо
        // «игроки × отряды × члены» раз в 4 тика
        Map<String, WarfareWorldData.Squad> squadOf = new HashMap<>();
        for (WarfareWorldData.Squad s : data.squadRegistry.squads) {
            for (String m : s.members) squadOf.putIfAbsent(m, s);
        }
        // имя команды в верхнем регистре — одно на команду, не на игрока
        Map<String, String> teamUpper = new HashMap<>();

        for (ServerPlayer p : players) {
            String pName = p.getScoreboardName();
            String pTeam = p.getTeam() != null
                    ? teamUpper.computeIfAbsent(p.getTeam().getName(), String::toUpperCase)
                    : "NEUTRAL";
            WarfareData wd = WarfareData.of(p);
            int squadId = wd.getInt(WarfareKeys.SQUAD_ID);
            if (squadId == 0) {
                squadId = -1;
            }

            boolean isLeader = wd.getBoolean(WarfareKeys.IS_SQUAD_LEADER);

            WarfareWorldData.Squad s = squadOf.get(pName);
            if (s != null) {
                squadId = s.id;
                if (s.leader.equals(pName)) {
                    isLeader = true;
                }
            }

            boolean inVehicle = p.getVehicle() != null;
            int vId = -1;
            int seatIdx = -1;
            if (inVehicle) {
                Entity vehicle = p.getVehicle();
                vId = vehicle.getId();
                seatIdx = vehicle.getPassengers().indexOf(p);
            }

            boolean downed = wd.getBoolean(WarfareKeys.IS_DOWNED);
            long shout = wd.getLong(WarfareKeys.LAST_MEDIC_SHOUT_TIME_MS);
            infoList.add(new MapPlayerInfo(
                    pName,
                    p.getUUID(),
                    p.getX(),
                    p.getZ(),
                    p.getYRot(),
                    squadId,
                    isLeader,
                    downed,
                    shout,
                    inVehicle,
                    vId,
                    seatIdx,
                    pTeam));
        }

        return infoList;
    }

    /** «Вне точки» — раньше уходил каждому игроку каждый тик (20 пакетов/с на игрока, в лобби тоже). */
    private static final PacketSyncPoint POINT_CLEAR =
            new PacketSyncPoint(false, "", "", 0.0F, false, "", false, "NONE", 0);
    /** Повтор того же состояния не чаще раза в секунду — на случай, если клиент сбросил своё. */
    private static final long POINT_RESEND_TICKS = 20L;

    private record SentPoint(PacketSyncPoint msg, long tick) {}

    // ServerPlayer пересоздаётся при респавне и уходе — слабые ключи чистятся сами; только серверный поток
    // CLEANUP: WeakHashMap по ServerPlayer — запись уходит вместе с объектом игрока при выходе
    private static final Map<ServerPlayer, SentPoint> LAST_POINT_SYNC = new java.util.WeakHashMap<>();

    /** Шлёт состояние точки, только если оно сменилось или прошла секунда с прошлой такой же отправки. */
    private static void sendPointSync(ServerPlayer player, PacketSyncPoint msg) {
        long now = GameClock.serverTicks();
        SentPoint last = LAST_POINT_SYNC.get(player);
        if (last != null && last.msg().sameAs(msg) && now - last.tick() < POINT_RESEND_TICKS) return;
        LAST_POINT_SYNC.put(player, new SentPoint(msg, now));
        PacketHandler.INSTANCE.send(PacketDistributor.PLAYER.with(() -> player), msg);
    }

    @SubscribeEvent
    public static void onWorldTick(LevelTickEvent event) {
        if (!event.level.isClientSide && event.phase == Phase.END) {
            ServerLevel level = (ServerLevel) event.level;
            WarfareWorldData data = WarfareWorldData.get(level);
            if (data.match.isPaused) return;
            List<ServerPlayer> levelPlayers = level.players();
            // захват — только пока идёт бой: не до старта, не после победы и не в подготовке «Вторжения» (как в
            // Squad — точки стоят, убыли тикетов тоже нет). Плашку точки у стоящих в зоне гасим
            if (!data.match.isGameStarted || data.match.invasionSetupActive) {
                for (ServerPlayer player : levelPlayers) sendPointSync(player, POINT_CLEAR);
                return;
            }
            Set<UUID> playersInPreciseZones = new HashSet<>();

            for (WarfareWorldData.CapturePoint point : data.match.capturePoints) {
                // игроков уровня ≤100 — дешевле, чем запрос сущностей по секциям на каждую точку каждый тик
                List<ServerPlayer> playersInBox = new ArrayList<>();
                for (ServerPlayer p : levelPlayers) {
                    if (p.getBoundingBox().intersects(point.area)) playersInBox.add(p);
                }
                int blueOnPointLiving = 0;
                int redOnPointLiving = 0;

                for (ServerPlayer p : playersInBox) {
                    if (p.isAlive()
                            && !p.isSpectator()
                            && !WarfareData.of(p).getBoolean(WarfareKeys.IS_DOWNED)
                            && point.isInside(p.position())
                            && p.getTeam() != null) {
                        if (p.getTeam().getName().equalsIgnoreCase("Blue")) {
                            blueOnPointLiving++;
                        } else if (p.getTeam().getName().equalsIgnoreCase("Red")) {
                            redOnPointLiving++;
                        }
                    }
                }

                boolean isTimeLocked = GameClock.worldTicks(level) < point.lockedUntilTick;
                // как в Squad: точку двигает большинство, поровну — оспорена; скорость — от перевеса, вражескую
                // сбивают от captureMinEnemy своих (CaptureRules)
                CaptureRules.Presence presence = CaptureRules.presence(blueOnPointLiving, redOnPointLiving);
                String dominantTeam = presence.team();
                boolean isContested = presence.contested();
                int alliesOnPoint = "BLUE".equals(dominantTeam) ? blueOnPointLiving : redOnPointLiving;
                float multiplier = CaptureRules.speedFactor(presence.advantage());
                boolean enoughPlayers = !dominantTeam.equals("NONE")
                        && CaptureRules.enoughPlayers(
                                point.owner, dominantTeam, alliesOnPoint, WarfareConfig.CAPTURE_MIN_ENEMY.get());

                int currentRate = 0;
                String teamToSync = "NONE";
                if (enoughPlayers && !isContested && !isTimeLocked) {
                    boolean isOwner = point.owner.equals(dominantTeam);
                    boolean isFullyCaptured = isOwner && point.progress >= 1.0F;
                    if (!isFullyCaptured && canCapture(point, dominantTeam, data)) {
                        teamToSync = dominantTeam;
                        boolean isNeutralizing = !point.owner.equals("NEUTRAL") && !point.owner.equals(dominantTeam)
                                || point.owner.equals("NEUTRAL")
                                        && !point.capturingTeam.equals("NONE")
                                        && !point.capturingTeam.equals(dominantTeam);
                        // |rate| — перевес бойцов (шевроны HUD — CaptureBar.arrows), знак — захват/сбивание
                        currentRate = presence.advantage();
                        if (isNeutralizing) {
                            currentRate = -currentRate;
                        }
                    }
                }

                for (ServerPlayer p : playersInBox) {
                    if (point.isInside(p.position())) {
                        playersInPreciseZones.add(p.getUUID());
                        boolean lockedUI = false;
                        String nextObjectiveForPlayer = "";
                        if (p.getTeam() != null) {
                            String teamKey = p.getTeam().getName().equalsIgnoreCase("Blue") ? "BLUE" : "RED";
                            if (isTimeLocked) {
                                lockedUI = true;
                                long totalSeconds = (point.lockedUntilTick - GameClock.worldTicks(level)) / 20L;
                                nextObjectiveForPlayer =
                                        // «@м:сс» — точка на таймере: HUD покажет «Откроется через», а не «Нужно: …»
                                        String.format("@%d:%02d", totalSeconds / 60L, totalSeconds % 60L);
                            } else if (!canCapture(point, teamKey, data)) {
                                lockedUI = true;
                                nextObjectiveForPlayer = findRequiredPointName(point, teamKey, data);
                            }
                        }

                        sendPointSync(
                                p,
                                new PacketSyncPoint(
                                        true,
                                        point.name,
                                        point.owner,
                                        point.progress,
                                        lockedUI,
                                        nextObjectiveForPlayer,
                                        isContested,
                                        teamToSync,
                                        currentRate));
                    }
                }

                boolean isBeingActivelyCaptured = false;
                if (enoughPlayers && !isContested && !isTimeLocked && canCapture(point, dominantTeam, data)) {
                    isBeingActivelyCaptured = true;
                    float baseSpeed = 1.0F / (point.captureTimeMinutes * 60 * 20);
                    String oldOwner = point.owner;
                    handleTeamInfluence(point, dominantTeam, multiplier, baseSpeed, data, level);
                    // захват — когда точка стала нашей (нейтрализация вражеской очков не даёт: иначе одна точка
                    // засчитывалась бы дважды — «враг → нейтральная» и «нейтральная → наша»)
                    if (!point.owner.equals(oldOwner) && point.owner.equalsIgnoreCase(dominantTeam)) {
                        for (ServerPlayer p : playersInBox) {
                            if (p.isAlive()
                                    && !p.isSpectator()
                                    && p.getTeam() != null
                                    && p.getTeam().getName().equalsIgnoreCase(dominantTeam)) {
                                MatchStatsTracker.get().recordCapture(p);
                            }
                        }
                    }
                    if (!point.owner.equals(oldOwner)
                            && !point.owner.equals("NEUTRAL")
                            && point.lockDurationMinutes > 0) {
                        point.lockedUntilTick = GameClock.worldTicks(level) + point.lockDurationMinutes * 60L * 20L;
                        data.setDirty();
                    }
                }

                if (!isBeingActivelyCaptured && !isContested && !isTimeLocked) {
                    float baseSpeed = 1.0F / (point.captureTimeMinutes * 60 * 20);
                    if (point.owner.equals("NEUTRAL") && point.progress > 0.0F) {
                        point.progress -= baseSpeed / 2.0F;
                        if (point.progress <= 0.0F) {
                            point.progress = 0.0F;
                            point.capturingTeam = "NONE";
                        }
                    } else if (!point.owner.equals("NEUTRAL") && point.progress < 1.0F) {
                        point.progress += baseSpeed / 2.0F;
                        if (point.progress >= 1.0F) {
                            point.progress = 1.0F;
                            point.capturingTeam = "NONE";
                        }
                    }
                }

                if (GameClock.worldTicks(level) % 10L == 0L) {
                    boolean isPointActive =
                            point.progress > 0.0F && point.progress < 1.0F || !point.capturingTeam.equals("NONE");
                    if (isPointActive) {
                        // одинаков для всех вне зоны — собрать один раз на точку
                        PacketSyncPoint outside = new PacketSyncPoint(
                                false,
                                point.name,
                                point.owner,
                                point.progress,
                                false,
                                "",
                                isContested,
                                point.capturingTeam,
                                0);
                        for (ServerPlayer player : levelPlayers) {
                            if (!playersInPreciseZones.contains(player.getUUID())) sendPointSync(player, outside);
                        }
                    }
                }
            }

            for (ServerPlayer player : levelPlayers) {
                if (!playersInPreciseZones.contains(player.getUUID())) {
                    sendPointSync(player, POINT_CLEAR);
                }
            }
        }
    }

    static void handleTeamInfluence(
            WarfareWorldData.CapturePoint point,
            String attackingTeam,
            float multiplier,
            float baseSpeed,
            WarfareWorldData data,
            ServerLevel level) {
        // Чистая логика захвата и тикетов — match.CaptureLogic; здесь только побочные эффекты
        float speedBoosted = baseSpeed * multiplier;
        boolean isInvasion = "invasion".equals(data.match.gameMode);
        switch (CaptureLogic.step(point, attackingTeam, speedBoosted)) {
            case CAPTURED -> {
                PacketHandler.INSTANCE.send(
                        PacketDistributor.ALL.noArg(), new PacketCaptureNotification(point.name, attackingTeam, false));
                if (isInvasion) point.invLocked = true;
                applyTickets(
                        data,
                        CaptureLogic.onCapturedPrimary(
                                point, attackingTeam, isInvasion, data.match.invasionCaptureBonus));
                if (isInvasion) {
                    // Защитник потерял последнюю точку — теряет все тикеты
                    String defenderTeam = CaptureLogic.opposite(attackingTeam);
                    boolean defenderHasPoints = false;
                    for (WarfareWorldData.CapturePoint cp : data.match.capturePoints) {
                        if (cp.owner.equals(defenderTeam)) {
                            defenderHasPoints = true;
                            break;
                        }
                    }
                    if (!defenderHasPoints) {
                        if (defenderTeam.equals("BLUE")) data.match.blueTickets = 0;
                        else data.match.redTickets = 0;
                    }
                }
                if (CaptureLogic.checkGameOverAfterCapture(point, isInvasion)) checkGameOver(level, data);
                applyTickets(data, CaptureLogic.onCapturedGain(point, attackingTeam));
                data.setDirty();
                sendSyncPacket(level, data);
            }
            case NEUTRALIZED -> {
                applyTickets(data, CaptureLogic.onNeutralizedPrimary(point, isInvasion));
                if (!isInvasion) checkGameOver(level, data);
                applyTickets(data, CaptureLogic.onNeutralizedGain(point, attackingTeam));
                CaptureLogic.resetToNeutral(point);
                PacketHandler.INSTANCE.send(
                        PacketDistributor.ALL.noArg(), new PacketCaptureNotification(point.name, attackingTeam, true));
                data.setDirty();
                sendSyncPacket(level, data);
            }
            case NONE -> {}
        }
    }

    static void applyTickets(WarfareWorldData data, CaptureLogic.Tickets delta) {
        data.match.blueTickets += delta.blue();
        data.match.redTickets += delta.red();
    }

    static void validateAndSync(ServerLevel level, boolean forceSend, boolean blueBleed, boolean redBleed) {
        WarfareWorldData data = WarfareWorldData.get(level);
        boolean changed = false;
        String dimKey = level.dimension().location().toString();
        changed |= validateRallies(level, data.structures.blueRallies);
        changed |= validateRallies(level, data.structures.redRallies);
        changed |= HubBlockEntity.takeSupplyDirty(dimKey);
        for (WarfareWorldData.HubInfo hub : data.structures.hubs) {
            if (hub.constructed && hub.dimension != null && hub.dimension.equals(dimKey) && level.isLoaded(hub.pos)) {
                // спавн выключают рация ниже 75 % / горящая, нет целого спавн-бункера, враги рядом (FobSpawn, Squad)
                changed |= com.pigeostudios.pwp.warfare.server.FobSpawnService.refresh(level, data, hub);

                if (level.getBlockEntity(hub.pos) instanceof HubBlockEntity hubBe
                        && (hub.materials != hubBe.getMaterials() || hub.ammo != hubBe.getAmmo())) {
                    hub.materials = hubBe.getMaterials();
                    hub.ammo = hubBe.getAmmo();
                    changed = true;
                }
            }
        }

        int rallyRadius = (Integer) WarfareConfig.RALLY_BLOCK_RADIUS.get();
        int rallyEnemiesRequired = (Integer) WarfareConfig.RALLY_BLOCK_ENEMY_COUNT.get();
        boolean anySquadStatusChanged = false;
        boolean teamBlueBlocked = false;
        boolean teamRedBlocked = false;

        for (WarfareWorldData.Squad squad : data.squadRegistry.squads) {
            if (squad.rallyPos != null && squad.rallyDimension.equals(dimKey)) {
                int enemies = getEnemyCount(level, squad.rallyPos, squad.team, rallyRadius);
                boolean currentlyBlocked = enemies >= rallyEnemiesRequired;
                if (squad.isRallyBlocked != currentlyBlocked) {
                    squad.isRallyBlocked = currentlyBlocked;
                    anySquadStatusChanged = true;
                }

                if (currentlyBlocked) {
                    if (squad.team.equalsIgnoreCase("Blue")) {
                        teamBlueBlocked = true;
                    } else {
                        teamRedBlocked = true;
                    }
                }
            }
        }

        boolean cachedBlue = lastBlueBlockedMap.getOrDefault(dimKey, false);
        boolean cachedRed = lastRedBlockedMap.getOrDefault(dimKey, false);
        // убыль — только при смене флага (раньше полный пакет всем каждую секунду всё время перевеса); снятые
        // тикеты досылает forceSend (bleedTicked в onServerTick)
        boolean cachedBlueBleed = lastBlueBleedMap.getOrDefault(dimKey, false);
        boolean cachedRedBleed = lastRedBleedMap.getOrDefault(dimKey, false);
        if (forceSend
                || changed
                || anySquadStatusChanged
                || teamBlueBlocked != cachedBlue
                || teamRedBlocked != cachedRed
                || blueBleed != cachedBlueBleed
                || redBleed != cachedRedBleed) {
            sendSyncPacket(level, data, blueBleed, redBleed, teamBlueBlocked, teamRedBlocked);
            if (anySquadStatusChanged) {
                PacketHandler.syncSquadsAll(data.squadRegistry.squads);
            }

            lastBlueBlockedMap.put(dimKey, teamBlueBlocked);
            lastRedBlockedMap.put(dimKey, teamRedBlocked);
        }

        if (changed || anySquadStatusChanged) {
            data.setDirty();
        }
    }

    /**
     * На паузе бой стоит, но команду игрок сменить может: без досылки у него остаются чужой состав на карте и
     * вкладке «Команды» и старые тикеты (ключ видимости сменился, а MapSync и SyncGameData на паузе молчали).
     */
    static void syncWhilePaused(ServerLevel level, WarfareWorldData data, long globalTick) {
        if (globalTick % com.pigeostudios.pwp.warfare.map.MapSync.SEND_EVERY_TICKS == 0) {
            com.pigeostudios.pwp.warfare.server.MapSyncService.tick(
                    level, data, buildPlayerInfo(level.players(), data));
        }
        // на паузе тикеты не убывают — плашка убыли гаснет (как раньше: синк паузы слал false), а после паузы
        // смена флага в validateAndSync включит её снова
        String pausedDim = level.dimension().location().toString();
        lastBlueBleedMap.remove(pausedDim);
        lastRedBleedMap.remove(pausedDim);
        if (globalTick % 20 == 0 && PacketHandler.viewersChanged(level.players())) {
            String dimKey = level.dimension().location().toString();
            sendSyncPacket(
                    level,
                    data,
                    false,
                    false,
                    lastBlueBlockedMap.getOrDefault(dimKey, false),
                    lastRedBlockedMap.getOrDefault(dimKey, false));
            PacketHandler.syncSquadsAll(data.squadRegistry.squads);
        }
    }

    static void validateAndSync(ServerLevel level, boolean forceSend) {
        validateAndSync(level, forceSend, false, false);
    }

    static boolean validateRallies(ServerLevel level, List<BlockPos> rallies) {
        return rallies.removeIf(
                pos -> level.isLoaded(pos) ? !(level.getBlockState(pos).getBlock() instanceof RallyPointBlock) : false);
    }

    /**
     * Враги в радиусе — блокировка ралли и ФОБа. Как при захвате и в Squad: лежащий раненый (нок) не блокирует.
     */
    public static int getEnemyCount(ServerLevel level, BlockPos pos, String allyTeamName, int radius) {
        AABB checkArea = new AABB(pos).inflate(radius);
        List<ServerPlayer> enemies = level.getEntitiesOfClass(ServerPlayer.class, checkArea);
        int count = 0;

        for (ServerPlayer p : enemies) {
            // мёртвый (экран смерти, тело в мире до возрождения) — не враг рядом
            if (!p.isSpectator()
                    && p.isAlive()
                    && p.getTeam() != null
                    && !p.getTeam().getName().equalsIgnoreCase(allyTeamName)
                    && !WarfareData.of(p).getBoolean(WarfareKeys.IS_DOWNED)) {
                count++;
            }
        }

        return count;
    }

    public static int getEnemyCount(ServerLevel level, BlockPos pos, String allyTeamName) {
        return getEnemyCount(level, pos, allyTeamName, 40);
    }

    public static void checkGameOver(ServerLevel level, WarfareWorldData data) {
        // бой не идёт или уже окончен (executeVictory снимает isGameStarted): снос ФОБа/ралли, потеря техники или
        // захват после победы не дают второй победы. Админская победа — forceVictory, мимо этой проверки
        if (!data.match.isGameStarted) return;
        // обе на нуле в одной пачке списаний — не «синие всегда проигрывают», а меньший минус/больше точек/жребий
        int blueOwned = 0;
        int redOwned = 0;
        if (data.match.blueTickets <= 0 && data.match.redTickets <= 0) {
            for (var point : data.match.capturePoints) {
                if ("BLUE".equalsIgnoreCase(point.owner)) blueOwned++;
                else if ("RED".equalsIgnoreCase(point.owner)) redOwned++;
            }
        }
        var winner = com.pigeostudios.pwp.warfare.match.TicketOutcome.decide(
                data.match.blueTickets,
                data.match.redTickets,
                blueOwned,
                redOwned,
                level.getRandom().nextBoolean());
        if (winner == com.pigeostudios.pwp.warfare.match.TicketBleed.Side.NONE) return;
        data.match.blueTickets = Math.max(0, data.match.blueTickets);
        data.match.redTickets = Math.max(0, data.match.redTickets);
        executeVictory(level, data, winner == com.pigeostudios.pwp.warfare.match.TicketBleed.Side.BLUE);
    }

    /** Принудительная победа (админ-панель): тот же путь, что окончание тикетов. */
    public static void forceVictory(ServerLevel level, WarfareWorldData data, boolean blueWon) {
        if (blueWon) data.match.redTickets = 0;
        else data.match.blueTickets = 0;
        executeVictory(level, data, blueWon);
    }

    static void executeVictory(ServerLevel level, WarfareWorldData data, boolean blueWon) {
        try {
            data.match.isGameStarted = false;
            // этап 3: правка раскладки «только на этот матч» пропадает с концом матча
            com.pigeostudios.pwp.warfare.server.map.MapLayoutService.onMatchEnded(level);
            data.setDirty();

            String winner = blueWon ? "BLUE" : "RED";

            // Capture stats snapshot + duration BEFORE finalizeMatch resets the tracker
            java.util.Map<String, com.pigeostudios.pwp.warfare.stats.PlayerMatchStats> matchStatsSnapshot =
                    new java.util.HashMap<>(MatchStatsTracker.get().getAllPlayers());
            int matchDurationSec =
                    (int) ((GameClock.realMillis() - MatchStatsTracker.get().getStartedAt()) / 1000);

            MatchStatsTracker.get().finalizeMatch(winner, data.match.blueTickets, data.match.redTickets);
            // турнир (docs/SOCIAL_PLAN.md §3.4): победитель пары сетки — в core
            com.pigeostudios.pwp.warfare.social.TournamentMatch.onVictory(level.getServer(), blueWon);

            String winnerName;
            String winnerFaction;
            if (blueWon) {
                winnerFaction = data.match.blueFaction;
                String factionName =
                        winnerFaction != null && !winnerFaction.equals("none") && !winnerFaction.equals("bluefor")
                                ? formatFactionName(winnerFaction)
                                : null;
                winnerName = factionName != null
                        ? factionName
                        : WarfareConfig.BLUE_TEAM_CUSTOM_NAME.get().toString();
                if (winnerName.isEmpty()) winnerName = "BLUE TEAM";
            } else {
                winnerFaction = data.match.redFaction;
                String factionName =
                        winnerFaction != null && !winnerFaction.equals("none") && !winnerFaction.equals("redfor")
                                ? formatFactionName(winnerFaction)
                                : null;
                winnerName = factionName != null
                        ? factionName
                        : WarfareConfig.RED_TEAM_CUSTOM_NAME.get().toString();
                if (winnerName.isEmpty()) winnerName = "RED TEAM";
            }

            // остаток тикетов числом — подпись на языке клиента собирает VictoryScreen
            String subText = String.valueOf(blueWon ? data.match.blueTickets : data.match.redTickets);
            // степень победы считает сервер: клиенту — только код, без тикетов врага
            String degree = com.pigeostudios.pwp.warfare.match.VictoryDegree.of(
                            blueWon ? data.match.blueTickets : data.match.redTickets,
                            blueWon ? data.match.blueStartTickets : data.match.redStartTickets,
                            com.pwp.api.match.GameModes.UNLIMITED_TICKETS)
                    .code();
            String loserFaction = blueWon ? data.match.redFaction : data.match.blueFaction;

            for (net.minecraft.server.level.ServerPlayer player : level.players()) {
                String uuid = player.getStringUUID();
                com.pigeostudios.pwp.warfare.stats.PlayerMatchStats ps = matchStatsSnapshot.get(uuid);
                String myTeam = com.pigeostudios.pwp.warfare.match.TeamVisibility.normalize(
                        player.getTeam() != null ? player.getTeam().getName() : null);
                byte outcome = myTeam == null
                        ? PacketOpenVictoryScreen.OUTCOME_NONE
                        : myTeam.equals(winner)
                                ? PacketOpenVictoryScreen.OUTCOME_WIN
                                : PacketOpenVictoryScreen.OUTCOME_LOSE;
                if (ps == null) {
                    PacketHandler.INSTANCE.send(
                            PacketDistributor.PLAYER.with(() -> player),
                            new PacketOpenVictoryScreen(
                                    winnerName,
                                    winnerFaction,
                                    subText,
                                    blueWon,
                                    0,
                                    0,
                                    0,
                                    0,
                                    0,
                                    0,
                                    0,
                                    0,
                                    0,
                                    matchDurationSec,
                                    degree,
                                    outcome,
                                    loserFaction));
                } else {
                    PacketHandler.INSTANCE.send(
                            PacketDistributor.PLAYER.with(() -> player),
                            new PacketOpenVictoryScreen(
                                    winnerName,
                                    winnerFaction,
                                    subText,
                                    blueWon,
                                    ps.kills,
                                    ps.deaths,
                                    ps.vehicleKills,
                                    ps.vehiclesDestroyed,
                                    ps.airVehiclesDestroyed,
                                    ps.captures,
                                    ps.revives,
                                    0,
                                    ps.score(),
                                    matchDurationSec,
                                    degree,
                                    outcome,
                                    loserFaction));
                }
            }
        } catch (Exception e) {
            org.slf4j.LoggerFactory.getLogger("executeVictory")
                    .error("Error in victory sequence: {}", e.getMessage(), e);
        }

        Scoreboard scoreboard = level.getScoreboard();
        PlayerTeam blueTeam = scoreboard.getPlayerTeam("Blue");
        PlayerTeam redTeam = scoreboard.getPlayerTeam("Red");
        if (blueTeam != null) {
            blueTeam.setAllowFriendlyFire(false);
        }

        if (redTeam != null) {
            redTeam.setAllowFriendlyFire(false);
        }

        String currentDim = level.dimension().location().toString();

        DownedHandler.clearKicked(); // новый бой — исключённые за тимкиллы снова могут зайти
        for (ServerPlayer player : level.players()) {

            if (!player.isCreative() && !player.isSpectator()) {
                if (WarfareData.of(player).getBoolean(WarfareKeys.IS_DOWNED)) {
                    DownedHandler.revivePlayer(player);
                }

                player.setHealth(player.getMaxHealth());
                WarfareData.of(player).putString(WarfareKeys.CURRENT_KIT, "Unassigned");
                WarfareData.of(player).remove(WarfareKeys.PENDING_KIT);
                player.getInventory().clearContent();
                ResupplyHandler.clearCurios(player);
                player.inventoryMenu.broadcastChanges();
                player.containerMenu.broadcastChanges();
                KitUtil.syncMyKit(player);
                String pTeam =
                        player.getTeam() != null ? player.getTeam().getName().toUpperCase() : "NEUTRAL";
                BlockPos spawnPos = null;
                if (pTeam.equals("BLUE")) {
                    spawnPos = data.match.blueSpawns.get(currentDim);
                } else if (pTeam.equals("RED")) {
                    spawnPos = data.match.redSpawns.get(currentDim);
                }

                if (spawnPos != null) {
                    player.setRespawnPosition(level.dimension(), spawnPos, 0.0F, true, false);
                    if (player.isAlive()) {
                        player.teleportTo(spawnPos.getX() + 0.5, spawnPos.getY(), spawnPos.getZ() + 0.5);
                    }
                }
            }
        }

        com.pigeostudios.pwp.warfare.server.MatchShutdown.schedule(
                level.getServer(), MatchStatsTracker.END_SCREEN_SECONDS * 20);
    }

    static String formatFactionName(String faction) {
        return faction.replace("_", " ").toUpperCase();
    }

    public static Component formatTime(int totalSecs) {
        int m = totalSecs / 60;
        int s = totalSecs % 60;
        Component c = m >= 1
                ? (s > 0
                        ? Component.translatable("pwpwarfare.msg.time.min_sec", m, s)
                        : Component.translatable("pwpwarfare.msg.time.min", m))
                : Component.translatable("pwpwarfare.msg.time.sec", s);
        return c.copy().withStyle(ChatFormatting.YELLOW);
    }

    static void sendTitleToLevel(ServerLevel level, Component text, ChatFormatting color) {
        Component title = text.copy().withStyle(color).withStyle(ChatFormatting.BOLD);

        for (ServerPlayer player : level.players()) {
            player.connection.send(new ClientboundSetTitlesAnimationPacket(0, 20, 10));
            player.connection.send(new ClientboundSetTitleTextPacket(title));
        }
    }

    static void broadcastTranslatable(ServerLevel level, String key, ChatFormatting color) {
        Component c = Component.translatable(key).withStyle(color);
        for (ServerPlayer p : level.players()) p.sendSystemMessage(c);
    }

    static void broadcastMessage(ServerLevel level, Component text, ChatFormatting color) {
        level.getServer().getPlayerList().broadcastSystemMessage(text.copy().withStyle(color), false);
    }

    /** Полный SyncGameData всем в измерении — склеенный до конца тика (MatchSyncBatch), флаги — текущие. */
    static void sendSyncPacket(ServerLevel level, WarfareWorldData data) {
        MatchSyncBatch.request(level, data);
    }

    /** Запомнить флаги убыли и ралли измерения и пометить его к рассылке (MatchSyncBatch). */
    static void sendSyncPacket(
            ServerLevel level,
            WarfareWorldData data,
            boolean blueBleed,
            boolean redBleed,
            boolean bBlocked,
            boolean rBlocked) {
        String dimKey = level.dimension().location().toString();
        lastBlueBleedMap.put(dimKey, blueBleed);
        lastRedBleedMap.put(dimKey, redBleed);
        lastBlueBlockedMap.put(dimKey, bBlocked);
        lastRedBlockedMap.put(dimKey, rBlocked);
        // единая сборка и рассылка по командам — PacketHandler (тут была копия createSyncPacket)
        MatchSyncBatch.request(level, data);
    }

    static boolean canCapture(WarfareWorldData.CapturePoint target, String team, WarfareWorldData data) {
        // правило порядка захвата — реестр режимов (AAS: цепочка, Invasion: + блокировки, Стычка: любой порядок)
        java.util.List<com.pwp.api.match.GameModes.PointState> all = new java.util.ArrayList<>();
        for (WarfareWorldData.CapturePoint p : data.match.capturePoints) all.add(pointState(p));
        return com.pwp.api.match.GameModes.canCapture(
                com.pwp.api.match.GameModes.orAas(data.match.gameMode),
                pointState(target),
                team,
                all,
                data.match.invasionDefender);
    }

    static com.pwp.api.match.GameModes.PointState pointState(WarfareWorldData.CapturePoint p) {
        return new com.pwp.api.match.GameModes.PointState(p.bluePriority, p.redPriority, p.owner, p.invLocked);
    }

    static void playSirenForTeam(ServerLevel level, String teamName) {
        for (ServerPlayer player : level.players()) {
            if (player.getTeam() != null && player.getTeam().getName().equalsIgnoreCase(teamName)) {
                player.playNotifySound((SoundEvent) ModSounds.SIREN_ALARM.get(), SoundSource.MASTER, 1.0F, 1.0F);
            }
        }
    }

    public static void checkSirenManual(ServerLevel level, WarfareWorldData data) {
        if (data.match.isGameStarted && (Boolean) WarfareConfig.LOW_TICKETS_SIREN.get()) {
            if (data.match.blueTickets <= 50 && data.match.blueTickets >= 0 && !data.match.playedBlueSiren) {
                playSirenForTeam(level, "Blue");
                data.match.playedBlueSiren = true;
                data.setDirty();
            }

            if (data.match.redTickets <= 50 && data.match.redTickets >= 0 && !data.match.playedRedSiren) {
                playSirenForTeam(level, "Red");
                data.match.playedRedSiren = true;
                data.setDirty();
            }
        }
    }

    static void checkCmdVoteStatus(ServerLevel level, MinecraftServer server, WarfareWorldData data, String team) {
        boolean isBlue = team.equals("BLUE");
        boolean active = isBlue ? data.squadRegistry.blueCmdVoteActive : data.squadRegistry.redCmdVoteActive;
        String candidateName =
                isBlue ? data.squadRegistry.blueCmdCandidateName : data.squadRegistry.redCmdCandidateName;
        int candidateId = isBlue ? data.squadRegistry.blueCmdCandidateId : data.squadRegistry.redCmdCandidateId;
        int timer = isBlue ? data.squadRegistry.blueCmdVoteTimer : data.squadRegistry.redCmdVoteTimer;
        Map<UUID, Boolean> votesMap = isBlue ? data.squadRegistry.blueCmdVotes : data.squadRegistry.redCmdVotes;
        if (active) {
            List<ServerPlayer> otherSLs = level.players().stream()
                    .filter(p -> p.getTeam() != null && p.getTeam().getName().equalsIgnoreCase(team))
                    .filter(p -> WarfareData.of(p).getBoolean(WarfareKeys.IS_SQUAD_LEADER))
                    .filter(p -> !p.getScoreboardName().equals(candidateName))
                    .toList();
            int totalVoters = otherSLs.size();
            long yes = votesMap.entrySet().stream()
                    .filter(e -> server.getPlayerList().getPlayer(e.getKey()) != null)
                    .filter(Entry::getValue)
                    .count();
            long no = votesMap.entrySet().stream()
                    .filter(e -> server.getPlayerList().getPlayer(e.getKey()) != null)
                    .filter(e -> !e.getValue())
                    .count();
            // CommanderVote: один лидер — сразу командир; по таймеру проходит, если «за» не меньше «против»
            var decision = com.pigeostudios.pwp.warfare.match.CommanderVote.decide(totalVoters, yes, no, timer <= 0);
            boolean win = decision == com.pigeostudios.pwp.warfare.match.CommanderVote.Result.WIN;
            boolean fail = decision == com.pigeostudios.pwp.warfare.match.CommanderVote.Result.FAIL;
            if (win || fail) {
                if (win) {
                    if (isBlue) {
                        data.squadRegistry.blueCMDId = candidateId;
                    } else {
                        data.squadRegistry.redCMDId = candidateId;
                    }

                    broadcastTeamMessage(
                            level,
                            team,
                            Component.translatable("pwpwarfare.msg.cmd.assigned", team, candidateName),
                            ChatFormatting.GREEN);
                } else {
                    broadcastTeamMessage(
                            level,
                            team,
                            Component.translatable("pwpwarfare.msg.cmd.rejected", team),
                            ChatFormatting.RED);
                }

                if (isBlue) {
                    data.squadRegistry.blueCmdVoteActive = false;
                    data.squadRegistry.blueCmdVotes.clear();
                } else {
                    data.squadRegistry.redCmdVoteActive = false;
                    data.squadRegistry.redCmdVotes.clear();
                }

                data.setDirty();
                PacketHandler.sendToAllClients(level, data);
            }
        }
    }

    static void broadcastTeamMessage(ServerLevel level, String team, Component text, ChatFormatting color) {
        Component message = text.copy().withStyle(color);

        for (ServerPlayer player : level.getServer().getPlayerList().getPlayers()) {
            if (player.getTeam() != null && player.getTeam().getName().equalsIgnoreCase(team)) {
                player.sendSystemMessage(message);
            }
        }
    }
}
