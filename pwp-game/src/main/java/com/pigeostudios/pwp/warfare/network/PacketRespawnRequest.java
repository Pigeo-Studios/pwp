package com.pigeostudios.pwp.warfare.network;

import com.pigeostudios.pwp.warfare.block.HubBlockEntity;
import com.pigeostudios.pwp.warfare.block.RallyPointBlock;
import com.pigeostudios.pwp.warfare.config.WarfareConfig;
import com.pigeostudios.pwp.warfare.data.state.WarfareData;
import com.pigeostudios.pwp.warfare.data.state.WarfareKeys;
import com.pigeostudios.pwp.warfare.events.DownedHandler;
import com.pigeostudios.pwp.warfare.match.SpawnRules;
import com.pigeostudios.pwp.warfare.server.FactionDataLoader;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.api.net.Net;
import com.pwp.api.util.PlayerFeedback;
import com.pwp.api.util.RequestGuard;
import java.util.Map;
import java.util.Random;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap.Types;

/**
 * Запрос деплоя (сеть v2): главная база, точка сбора или ФОБ. Тип проверяется в {@link
 * #validate()} ({@link SpawnRules#validateType}), состояние игрока — {@link SpawnRules#denyReason}:
 * живой игрок на поле не может телепортироваться и получить кит повторно. Антиспам — {@link
 * #GUARD} (один запрос в секунду на игрока).
 */
public record PacketRespawnRequest(String type) implements Net.C2S {
    /** Антиспам: не чаще одного запроса деплоя в секунду на игрока. */
    private static final RequestGuard GUARD = new RequestGuard(1000);

    private static final String GUARD_TYPE = "respawn";

    public static void encode(PacketRespawnRequest msg, FriendlyByteBuf buf) {
        buf.writeUtf(msg.type, SpawnRules.MAX_TYPE_LENGTH);
    }

    public static PacketRespawnRequest decode(FriendlyByteBuf buf) {
        return new PacketRespawnRequest(buf.readUtf(SpawnRules.MAX_TYPE_LENGTH));
    }

    @Override
    public String validate() {
        return SpawnRules.validateType(type);
    }

    @Override
    public void handle(ServerPlayer player) {
        if (!GUARD.tryAcquire(player.getUUID(), GUARD_TYPE)) return;
        GUARD.release(player.getUUID(), GUARD_TYPE);
        String denied = SpawnRules.denyReason(new SpawnRules.PlayerState(
                player.isDeadOrDying(),
                player.gameMode.getGameModeForPlayer() == GameType.SPECTATOR,
                WarfareData.of(player).getBoolean(WarfareKeys.IS_DOWNED),
                com.pigeostudios.pwp.warfare.events.DownedHandler.isKickedForTeamkills(player)));
        if (denied != null) {
            PlayerFeedback.deny(player, denied);
            return;
        }
        // пауза: мёртвые не деплоятся (и не тратят патроны ФОБа), пока матч стоит
        if (com.pigeostudios.pwp.warfare.events.MatchPauseGuard.isFrozen(player)) {
            PlayerFeedback.deny(player, "pwpwarfare.pause.denied");
            return;
        }
        // таймер возрождения — на сервере (нок = «сдаться», его не держим)
        int left = respawnSecondsLeft(player);
        if (left > 0) {
            com.pwp.api.util.PlayerFeedback.deny(player, "pwpwarfare.msg.spawn.wait", left);
            return;
        }
        // волны у ралли и ФОБа (как в Squad): клиент ставит деплой в очередь и шлёт в окно волны
        SpawnRules.SpawnType st = SpawnRules.parse(type);
        if (st != null
                && SpawnRules.waved(st.kind())
                && !player.isCreative()
                && !WarfareData.of(player).getBoolean(WarfareKeys.IS_DOWNED)) {
            int wave = SpawnRules.waveSecondsLeft(
                    player.serverLevel().getGameTime(), WAVE_TOLERANCE_TICKS, SpawnRules.waveTicks(st.kind()));
            if (wave > 0) {
                WAVE_BLOCKED.put(player.getUUID(), com.pwp.api.time.GameClock.serverTicks(player.server));
                com.pwp.api.util.PlayerFeedback.deny(player, "pwpwarfare.msg.spawn.wave", wave);
                return;
            }
        }
        process(player, type);
    }

    /** Запас на сеть при проверке окна волны, тиков. */
    private static final int WAVE_TOLERANCE_TICKS = 10;

    /** Отказ по волне: ванильное «возродиться» следом в том же пакете тоже не пропускаем. */
    private static final java.util.Map<java.util.UUID, Long> WAVE_BLOCKED =
            new java.util.concurrent.ConcurrentHashMap<>();

    /** Сколько секунд игроку ещё ждать деплоя (0 — можно); нок, креатив и лобби (там нет матча) не ждут. */
    public static int respawnSecondsLeft(ServerPlayer player) {
        if (WarfareData.of(player).getBoolean(WarfareKeys.IS_DOWNED) || player.isCreative()) return 0;
        if (com.pwp.api.lobby.LobbyActions.get() != null) return 0;
        WarfareWorldData data = WarfareWorldData.get(player.serverLevel());
        return SpawnRules.respawnSecondsLeft(
                DIED_AT.getOrDefault(player.getUUID(), -1L),
                com.pigeostudios.pwp.warfare.events.MatchPauseGuard.matchTicks(player.server),
                data.match.respawnTimer);
    }

    /** Ванильное «возродиться» (RespawnTimerMixin): мёртвый игрок не встаёт раньше таймера. */
    public static boolean respawnBlocked(ServerPlayer player) {
        if (!player.isDeadOrDying()) return false;
        // пауза: деплой уже отклонён, ванильное «возродиться» тоже ждёт конца паузы
        if (com.pigeostudios.pwp.warfare.events.MatchPauseGuard.isFrozen(player)) return true;
        Long w = WAVE_BLOCKED.get(player.getUUID());
        if (w != null && com.pwp.api.time.GameClock.serverTicks(player.server) - w < 40) return true;
        return respawnSecondsLeft(player) > 0;
    }

    /** Момент смерти игрока (тики матча без пауз, {@code MatchPauseGuard.matchTicks}) — для таймера возрождения. */
    private static final java.util.Map<java.util.UUID, Long> DIED_AT = new java.util.concurrent.ConcurrentHashMap<>();

    /** Запомнить смерть игрока (зовёт обработчик смерти). */
    public static void recordDeath(ServerPlayer player) {
        DIED_AT.put(player.getUUID(), com.pigeostudios.pwp.warfare.events.MatchPauseGuard.matchTicks(player.server));
    }

    /** Метка смерти старше этого (тики матча) таймеру возрождения уже не нужна — чистится при выходах. */
    private static final long DIED_AT_STALE_TICKS = 20L * 60 * 30;

    /**
     * Забыть игрока в антиспаме (выход с сервера). Метку смерти не забываем: перезаход не обнуляет таймер
     * возрождения; она снимается деплоем, а устаревшие (старше {@link #DIED_AT_STALE_TICKS}) — здесь же.
     */
    public static void forget(java.util.UUID player) {
        GUARD.forget(player);
        WAVE_BLOCKED.remove(player);
        net.minecraft.server.MinecraftServer server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
        if (server != null) {
            long now = com.pigeostudios.pwp.warfare.events.MatchPauseGuard.matchTicks(server);
            DIED_AT.values().removeIf(t -> now - t > DIED_AT_STALE_TICKS);
        }
    }

    /**
     * Возрождение игрока по типу спавна; вызывается из пакета (после проверки состояния) и из
     * отложенного деплоя (состояние проверено при откладывании и сверено со снимком).
     */
    public static void process(ServerPlayer player, String type) {
        process(player, type, false);
    }

    /** @param withoutKit деплой без кита — киты не загрузились вовремя, кит выдаст FactionDataLoader после загрузки */
    public static void process(ServerPlayer player, String type, boolean withoutKit) {
        {
            if (WarfareData.of(player).getBoolean(WarfareKeys.IS_DOWNED)) {
                DownedHandler.forceGiveUp(player);
                return;
            }
            if (!withoutKit && !FactionDataLoader.kitsReady(FactionDataLoader.teamOf(player))) {
                // Киты команды ещё грузятся из core-service — деплой выполнится после загрузки
                FactionDataLoader.deferDeploy(player, type);
                return;
            }
            ServerLevel level = player.serverLevel();
            WarfareWorldData data = WarfareWorldData.get(level);
            BlockPos targetPos = null;
            ResourceKey<Level> targetDimension = level.dimension();
            String currentDim = level.dimension().location().toString();
            boolean useCustomSpawn = false;
            // владелец ралли/ФОБа, на котором появился боец (очко «союзник появился на твоём»), "" — мейн
            String spawnOwner = "";
            // BLUE/RED по scoreboard-команде; без команды или в прочей — NEUTRAL (раньше всё не-синее шло в RED)
            String team = com.pigeostudios.pwp.warfare.util.Teams.orNeutral(player);

            boolean isBlue = team.equals("BLUE");
            Map<String, BlockPos> mainSpawns = isBlue
                    ? data.match.blueSpawns
                    : (team.equals("RED") ? data.match.redSpawns : data.match.neutralSpawns);
            SpawnRules.SpawnType spawn = SpawnRules.parse(type);
            if (spawn == null) return;
            if (spawn.kind() == SpawnRules.SpawnType.Kind.MAIN) {
                if (mainSpawns.containsKey(currentDim)) {
                    targetPos = mainSpawns.get(currentDim);
                    useCustomSpawn = true;
                }
            } else if (spawn.kind() == SpawnRules.SpawnType.Kind.RALLY) {
                String pName = player.getScoreboardName();
                WarfareWorldData.Squad mySquad = getPlayerSquad(pName, data);
                if (mySquad != null && mySquad.rallyPos != null) {
                    if (mySquad.isRallyBlocked && !player.isCreative()) {
                        PlayerFeedback.deny(player, "pwpwarfare.msg.spawn.rally_threat");
                        return;
                    }

                    String rallyDim = mySquad.rallyDimension != null ? mySquad.rallyDimension : "minecraft:overworld";
                    if (!rallyDim.equals(currentDim)) {
                        PlayerFeedback.deny(player, "pwpwarfare.msg.spawn.rally_other_dim");
                        return;
                    }

                    if (!level.isLoaded(mySquad.rallyPos)
                            || !(level.getBlockState(mySquad.rallyPos).getBlock() instanceof RallyPointBlock)) {
                        PlayerFeedback.deny(player, "pwpwarfare.msg.spawn.rally_destroyed");
                        return;
                    }

                    targetPos = findRandomSafeSpawn(level, mySquad.rallyPos, 10, 0);
                    useCustomSpawn = true;
                    if (targetPos == null) {
                        targetPos = mainSpawns.get(currentDim);
                        player.displayClientMessage(
                                Component.translatable("pwpwarfare.msg.spawn.rally_blocked")
                                        .withStyle(ChatFormatting.YELLOW),
                                true);
                    } else {
                        spawnOwner = mySquad.rallyOwner;
                    }
                }
            } else if (spawn.kind() == SpawnRules.SpawnType.Kind.HUB) {
                BlockPos reqPos = new BlockPos(spawn.x(), spawn.y(), spawn.z());

                for (WarfareWorldData.HubInfo h : data.structures.hubs) {
                    if (h.pos.equals(reqPos) && h.team.equalsIgnoreCase(team) && h.constructed) {
                        // как в Squad (FobSpawn): рация не ниже 75 % и не горит, целый спавн-бункер (где он нужен),
                        // нет перевеса врагов — каждое со своей причиной
                        com.pigeostudios.pwp.warfare.build.FobSpawn.Reason why =
                                com.pigeostudios.pwp.warfare.server.FobSpawnService.evaluate(level, data, h);
                        if (why != null && !player.isCreative()) {
                            PlayerFeedback.deny(player, why.langKey);
                            return;
                        }

                        // сначала место, потом цена: раньше патроны ФОБа списывались, а игрока без места слали в мейн;
                        // у бункера — вокруг него за мешками, без бункера — у рации, как раньше
                        BlockPos center = com.pigeostudios.pwp.warfare.server.FobSpawnService.spawnCenter(h);
                        BlockPos fobSpot = center.equals(reqPos)
                                ? findRandomSafeSpawn(level, reqPos, 10, 0)
                                : findRandomSafeSpawn(
                                        level,
                                        center,
                                        com.pigeostudios.pwp.warfare.build.FobSpawn.HAB_SPAWN_RADIUS,
                                        com.pigeostudios.pwp.warfare.build.FobSpawn.HAB_SPAWN_MIN_OFFSET);
                        if (fobSpot == null) {
                            PlayerFeedback.deny(player, "pwpwarfare.msg.spawn.fob_blocked");
                            return;
                        }
                        boolean spawnCosts = (Boolean) WarfareConfig.HUB_SPAWN_COSTS_MATERIALS.get();
                        int spawnCost = (Integer) WarfareConfig.HUB_SPAWN_MATERIAL_COST.get();
                        if (spawnCosts) {
                            level.getChunkSource().getChunk(reqPos.getX() >> 4, reqPos.getZ() >> 4, true);
                            if (!(level.getBlockEntity(reqPos) instanceof HubBlockEntity hubBe)) {
                                PlayerFeedback.deny(player, "pwpwarfare.msg.spawn.fob_missing");
                                return;
                            }

                            String deny = com.pigeostudios.pwp.warfare.build.FobSupply.spawnDeny(
                                    true, hubBe.getAmmo(), spawnCost);
                            if (deny != null) {
                                com.pwp.api.util.PlayerFeedback.deny(player, deny, hubBe.getAmmo(), spawnCost);
                                return;
                            }

                            hubBe.consumeAmmo(spawnCost);
                            h.ammo = hubBe.getAmmo();
                            data.setDirty();
                            PacketHandler.sendToAllClients(level, data);
                        }

                        targetPos = fobSpot;
                        useCustomSpawn = true;
                        spawnOwner = h.owner;
                        break;
                    }
                }
            }

            if (useCustomSpawn && targetPos != null) {
                player.setRespawnPosition(targetDimension, targetPos, 0.0F, true, false);
                player.teleportTo(
                        level,
                        targetPos.getX() + 0.5,
                        targetPos.getY(),
                        targetPos.getZ() + 0.5,
                        player.getYRot(),
                        0.0F);
                if (player.gameMode.getGameModeForPlayer() == GameType.SPECTATOR) {
                    player.setGameMode(GameType.SURVIVAL);
                }

                if (data.match.isGameStarted && !withoutKit) {
                    // и атакующим в подготовке Invasion (как в Squad) — их держит мейн
                    ResupplyHandler.applyKitOnSpawn(player, data);
                }
                if (data.match.isGameStarted && spawnOwner != null && !spawnOwner.isEmpty()) {
                    com.pigeostudios.pwp.warfare.stats.MatchStatsTracker.get().recordSpawnOn(player, spawnOwner);
                }
                // журнал персонала: кто где появился (logs/pwp-staff.log)
                com.pigeostudios.pwp.warfare.server.StaffLog.deploy(player, type, targetPos);
                // возродился — метка смерти больше не нужна (следующую поставит следующая смерть)
                DIED_AT.remove(player.getUUID());
            } else {
                PlayerFeedback.deny(player, "pwpwarfare.msg.spawn.unavailable");
            }
        }
    }

    private static WarfareWorldData.Squad getPlayerSquad(String playerName, WarfareWorldData data) {
        for (WarfareWorldData.Squad s : data.squadRegistry.squads) {
            if (s.members.contains(playerName)) {
                return s;
            }
        }

        return null;
    }

    /**
     * Случайная безопасная точка для возрождения в радиусе от центра; {@code minOffset} — ближе этого по обеим осям не
     * брать (спавн-бункер: ядро и мешки вокруг).
     */
    private static BlockPos findRandomSafeSpawn(ServerLevel level, BlockPos center, int radius, int minOffset) {
        Random rand = new Random();

        for (int i = 0; i < 100; i++) {
            int dx = rand.nextInt(radius * 2 + 1) - radius;
            int dz = rand.nextInt(radius * 2 + 1) - radius;
            if (Math.abs(dx) < minOffset && Math.abs(dz) < minOffset) continue;
            BlockPos surface = level.getHeightmapPos(Types.MOTION_BLOCKING_NO_LEAVES, center.offset(dx, 0, dz));

            for (int dy = 1; dy >= -2; dy--) {
                BlockPos candidate = surface.offset(0, dy, 0);
                if (isValidSpawnSpot(level, candidate)) {
                    return candidate;
                }
            }
        }

        return null;
    }

    // Проверяет, безопасно ли место: свободное пространство, твёрдая земля, нет лавы/кактусов
    private static boolean isValidSpawnSpot(ServerLevel level, BlockPos pos) {
        BlockState feet = level.getBlockState(pos);
        BlockState head = level.getBlockState(pos.above());
        BlockState ground = level.getBlockState(pos.below());
        boolean spaceClear = feet.getCollisionShape(level, pos).isEmpty()
                && head.getCollisionShape(level, pos.above()).isEmpty();
        boolean groundSolid = ground.isFaceSturdy(level, pos.below(), Direction.UP);
        boolean notDangerous = !feet.is(Blocks.LAVA)
                && !feet.is(Blocks.FIRE)
                && !ground.is(Blocks.LAVA)
                && !feet.is(Blocks.WATER)
                && !head.is(Blocks.WATER);
        return spaceClear && groundSolid && notDangerous;
    }
}
