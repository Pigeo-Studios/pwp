package com.pigeostudios.pwp.warfare.server;

import com.pigeostudios.pwp.warfare.block.ModBlocks;
import com.pigeostudios.pwp.warfare.vehicles.PadTimer;
import com.pigeostudios.pwp.warfare.world.VehiclePad;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.api.time.GameClock;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.AreaEffectCloud;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.Marker;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;

/**
 * Площадки техники (этап 16b, как в Squad): таймеры выезда, проверка «площадка занята» (машина или игрок на ней — ждём,
 * не спавним машину в машину), выставление через {@link VehicleSpawning}. Блока в мире нет; старый блок-спавнер на
 * месте слота снимается при первой прогрузке чанка (миграция). Тик — из {@code GameLogicEvents}, раз в {@link #PERIOD}.
 */
public final class VehiclePadService {
    /** Шаг тика площадок, тиков сервера (таймеры в секундах — полсекунды точности достаточно). */
    public static final int PERIOD = 10;

    private VehiclePadService() {}

    public static void tick(ServerLevel level, WarfareWorldData data) {
        if (data.vehicles.pads.isEmpty()) return;
        var m = data.match;
        // стейджинг (этап 4): техника стоит в мейне с ожидания; атакующие Invasion в подготовке — тоже (как в Squad:
        // мейн их держит, MainZoneGuard)
        boolean active = m.isGameStarted || m.waitingActive || m.countdownActive;
        long now = GameClock.worldTicks(level);
        Set<BlockPos> alive = new HashSet<>();
        for (var v : data.vehicles.markedVehicles) {
            if (v.spawnerPos != null) alive.add(v.spawnerPos);
        }
        for (VehiclePad pad : data.vehicles.pads.values()) {
            boolean loaded = level.isLoaded(pad.pos);
            if (loaded) removeLegacyBlock(level, pad.pos);
            if (!pad.hasVehicle()) {
                pad.timer.reset();
                continue;
            }
            // команда ещё голосует за дивизию — машины выставим по итогу
            if (DivisionVoteService.pending(data, pad.team)) continue;
            boolean isAlive = alive.contains(pad.pos);
            boolean occupied = !loaded || (!isAlive && occupied(level, pad));
            PadTimer.Action a = pad.timer.step(now, active, isAlive, occupied, pad.initialSec, pad.respawnSec);
            if (a == PadTimer.Action.SPAWN) {
                clearWrecks(level, pad); // новая машина не встаёт в остов (он площадку не занимает)
                Entity spawned = VehicleSpawning.spawn(
                        level, pad.pos, pad.yaw, pad.vehicleId, pad.inventory::get, pad.category, pad.skin);
                pad.timer.spawned(); // не вышло (нет сущности) — повтор по таймеру респавна, лог в VehicleSpawning
                if (spawned != null) applyReserve(data, pad, spawned);
            } else if (a == PadTimer.Action.BLOCKED && loaded) {
                tellBlockers(level, pad);
            }
        }
        refreshInfos(data, alive);
    }

    /** На площадке техника или живой игрок (не наблюдатель) — выезд ждёт. */
    static boolean occupied(ServerLevel level, VehiclePad pad) {
        List<Entity> found = level.getEntities((Entity) null, padBox(pad), VehiclePadService::blocksPad);
        return !found.isEmpty();
    }

    /**
     * Машина ждёт, а площадку держат свои (стоят на ней или оставили там машину): им — плашка «площадка занята —
     * освободите её», иначе выезд молча не происходил. Чужим не говорим (раскрыло бы готовую к выезду машину).
     */
    private static void tellBlockers(ServerLevel level, VehiclePad pad) {
        for (Entity e : level.getEntities((Entity) null, padBox(pad), VehiclePadService::blocksPad)) {
            for (Entity rider : e instanceof Player ? List.of(e) : e.getPassengers()) {
                if (rider instanceof net.minecraft.server.level.ServerPlayer sp
                        && pad.team.equalsIgnoreCase(com.pigeostudios.pwp.warfare.util.Teams.of(sp))) {
                    com.pwp.api.util.PlayerFeedback.info(sp, "gui.pwpwarfare.map.vehicle.pad_blocked_hint");
                }
            }
        }
    }

    /** Остовы на площадке перед выставлением — убрать без последствий боя (потеря уже учтена). */
    private static void clearWrecks(ServerLevel level, VehiclePad pad) {
        List<Entity> wrecks = level.getEntities(
                (Entity) null,
                padBox(pad),
                e -> e.isAlive()
                        && (com.pigeostudios.pwp.warfare.events.VehicleLossEvents.isWreck(e)
                                || e instanceof com.atsuishio.superbwarfare.entity.vehicle.TurretWreckEntity));
        for (Entity wreck : wrecks) {
            wreck.ejectPassengers();
            VehicleActionService.removeQuietly(wreck);
        }
    }

    private static AABB padBox(VehiclePad pad) {
        int h = pad.size.half;
        return new AABB(
                pad.pos.getX() + 0.5 - h,
                pad.pos.getY(),
                pad.pos.getZ() + 0.5 - h,
                pad.pos.getX() + 0.5 + h,
                pad.pos.getY() + 1 + pad.size.height,
                pad.pos.getZ() + 0.5 + h);
    }

    /**
     * Занимают площадку игроки (не творческий/наблюдатель) и техника (MISC: машины, лодки); мобы и предметы — нет.
     * Остов SBW (и отлетевшая башня) — не препятствие: он жив как сущность, но перед выставлением его убирает
     * {@link #clearWrecks}, а без выставления — {@code VehicleLossEvents.settleWrecks} через минуту.
     */
    private static boolean blocksPad(Entity e) {
        if (!e.isAlive() || e.isSpectator()) return false;
        if (e instanceof Player p) return !p.isCreative();
        if (e.getType().getCategory() != MobCategory.MISC) return false;
        if (com.pigeostudios.pwp.warfare.events.VehicleLossEvents.isWreck(e)
                || e instanceof com.atsuishio.superbwarfare.entity.vehicle.TurretWreckEntity) return false;
        return !(e instanceof ItemEntity
                || e instanceof ExperienceOrb
                || e instanceof Projectile
                || e instanceof AreaEffectCloud
                || e instanceof Display
                || e instanceof Marker);
    }

    /**
     * БК слота машины (слоты 1–32 для пополнения техники у снабжения/ящика): площадка, иначе старый блок-спавнер;
     * null — слота нет или его чанк не загружен.
     */
    public static java.util.function.IntFunction<ItemStack> loadout(ServerLevel level, BlockPos spawnerPos) {
        VehiclePad pad = WarfareWorldData.get(level).vehicles.padAt(spawnerPos);
        if (pad != null) return pad.inventory::get;
        if (level.isLoaded(spawnerPos)
                && level.getBlockEntity(spawnerPos)
                        instanceof com.pigeostudios.pwp.warfare.block.VehicleSpawnerBlockEntity spawner) {
            return spawner.inventory::getStackInSlot;
        }
        return null;
    }

    private static void removeLegacyBlock(ServerLevel level, BlockPos pos) {
        if (level.getBlockState(pos).is(ModBlocks.VEHICLE_SPAWNER_BLOCK.get())) {
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
        }
    }

    /** Состояние площадок для карты/деплоя ({@code SpawnerInfo}, рассылка — только своей команде). */
    private static void refreshInfos(WarfareWorldData data, Set<BlockPos> alive) {
        var infos = data.vehicles.spawnerInfos;
        infos.removeIf(s -> s.pos != null && data.vehicles.pads.containsKey(s.pos));
        for (VehiclePad pad : data.vehicles.pads.values()) {
            if (!pad.hasVehicle()) continue;
            ItemStack marker = pad.inventory.get(0);
            if (marker.isEmpty()) continue;
            var info = new WarfareWorldData.SpawnerInfo(
                    pad.pos,
                    pad.team,
                    pad.markerType(),
                    pad.penalty(),
                    pad.respawnSec,
                    pad.timer.targetTick(),
                    alive.contains(pad.pos),
                    pad.timer.hasSpawnedOnce());
            info.category = pad.category;
            info.vehicleName = pad.vehicleName;
            info.vehicleId = pad.vehicleId;
            info.displayName = pad.displayName;
            info.blocked = pad.timer.blocked();
            if (pad.reservedSquad != 0 && squadOf(data, pad.team, pad.reservedSquad) == null) pad.reservedSquad = 0;
            info.reservedSquad = pad.reservedSquad;
            infos.add(info);
        }
    }

    /** Выехавшая машина зарезервированного слота — сразу за отрядом (если он жив); резерв снят. */
    private static void applyReserve(WarfareWorldData data, VehiclePad pad, Entity v) {
        int squad = pad.reservedSquad;
        pad.reservedSquad = 0;
        if (squad == 0 || squadOf(data, pad.team, squad) == null) return;
        // лимит VehicleClaim — с учётом других резервов (командир раздаёт резервы без лимита): у предела машина
        // выезжает свободной
        if (!com.pigeostudios.pwp.warfare.vehicles.VehicleClaim.canClaimMore(
                VehicleActionService.claimsOf(data, pad.team, squad, v.getUUID()))) return;
        com.pigeostudios.pwp.warfare.data.state.WarfareData.of(v)
                .putInt(com.pigeostudios.pwp.warfare.data.state.WarfareKeys.VEHICLE_CLAIM_SQUAD, squad);
        com.pigeostudios.pwp.warfare.data.state.WarfareData.of(v)
                .putString(com.pigeostudios.pwp.warfare.data.state.WarfareKeys.VEHICLE_CLAIM_TEAM, pad.team);
        for (var r : data.vehicles.markedVehicles) if (r.uuid.equals(v.getUUID())) r.claimSquad = squad;
    }

    private static WarfareWorldData.Squad squadOf(WarfareWorldData data, String team, int id) {
        for (var s : data.squadRegistry.squads) if (s.id == id && s.team.equalsIgnoreCase(team)) return s;
        return null;
    }

    /** ПКМ по площадке на карте: резерв слота ({@link com.pigeostudios.pwp.warfare.vehicles.PadReserve}). */
    static void reserve(net.minecraft.server.level.ServerPlayer p, BlockPos pos) {
        WarfareWorldData data = WarfareWorldData.get(p.serverLevel());
        VehiclePad pad = data.vehicles.padAt(pos);
        String team = com.pigeostudios.pwp.warfare.util.Teams.of(p);
        if (pad == null || team.isEmpty() || !pad.team.equalsIgnoreCase(team)) {
            com.pwp.api.util.PlayerFeedback.deny(p, "pwpwarfare.msg.pad.not_found");
            return;
        }
        boolean commander = MarkerManager.isCommander(p, team);
        int cmdId = team.toUpperCase(java.util.Locale.ROOT).contains("BLUE")
                ? data.squadRegistry.blueCMDId
                : data.squadRegistry.redCMDId;
        List<Integer> squads = data.squadRegistry.squads.stream()
                .filter(s -> s.team.equalsIgnoreCase(team) && s.id != cmdId)
                .map(s -> s.id)
                .sorted()
                .toList();
        var wd = com.pigeostudios.pwp.warfare.data.state.WarfareData.of(p);
        int mySquad = wd.getInt(com.pigeostudios.pwp.warfare.data.state.WarfareKeys.SQUAD_ID);
        boolean leader = wd.getBoolean(com.pigeostudios.pwp.warfare.data.state.WarfareKeys.IS_SQUAD_LEADER);
        // закрепления и резервы других площадок (этот слот считается, только если он уже наш — тогда клик снимает)
        int claims = VehicleActionService.claimsOf(data, team, mySquad, null);
        if (pad.reservedSquad == mySquad && mySquad != 0) claims--;
        var r = com.pigeostudios.pwp.warfare.vehicles.PadReserve.click(
                pad.reservedSquad, squads, commander, mySquad, leader, claims);
        if (r.denied()) {
            com.pwp.api.util.PlayerFeedback.deny(p, r.denyKey());
            return;
        }
        pad.reservedSquad = r.squad();
        refreshInfos(data, aliveSet(data));
        com.pigeostudios.pwp.warfare.network.PacketHandler.syncSpawners(
                new java.util.ArrayList<>(p.server.getPlayerList().getPlayers()), data.vehicles.spawnerInfos);
        var sq = squadOf(data, team, r.squad());
        if (sq != null) com.pwp.api.util.PlayerFeedback.info(p, "pwpwarfare.msg.pad.reserved", sq.name);
        else com.pwp.api.util.PlayerFeedback.info(p, "pwpwarfare.msg.pad.unreserved");
    }

    private static Set<BlockPos> aliveSet(WarfareWorldData data) {
        Set<BlockPos> alive = new HashSet<>();
        for (var v : data.vehicles.markedVehicles) if (v.spawnerPos != null) alive.add(v.spawnerPos);
        return alive;
    }

    /** C2S: резерв слота площадки — только позиция, право и отряд сервер решает сам. */
    public record Reserve(BlockPos pos) implements com.pwp.api.net.Net.C2S {
        public static void encode(Reserve m, net.minecraft.network.FriendlyByteBuf b) {
            b.writeBlockPos(m.pos);
        }

        public static Reserve decode(net.minecraft.network.FriendlyByteBuf b) {
            return new Reserve(b.readBlockPos());
        }

        @Override
        public void handle(net.minecraft.server.level.ServerPlayer sender) {
            reserve(sender, pos);
        }
    }

    public static int register(net.minecraftforge.network.simple.SimpleChannel ch, int id) {
        return new com.pwp.api.net.Net.Registrar(ch, id)
                .c2s(Reserve.class, Reserve::encode, Reserve::decode)
                .nextId();
    }
}
