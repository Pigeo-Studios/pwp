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
            boolean isAlive = alive.contains(pad.pos);
            boolean occupied = !loaded || (!isAlive && occupied(level, pad));
            PadTimer.Action a = pad.timer.step(now, active, isAlive, occupied, pad.initialSec, pad.respawnSec);
            if (a == PadTimer.Action.SPAWN) {
                VehicleSpawning.spawn(level, pad.pos, pad.yaw, pad.vehicleId, pad.inventory::get, pad.category);
                pad.timer.spawned(); // не вышло (нет сущности) — повтор по таймеру респавна, лог в VehicleSpawning
            }
        }
        refreshInfos(data, alive);
    }

    /** На площадке техника или живой игрок (не наблюдатель) — выезд ждёт. */
    static boolean occupied(ServerLevel level, VehiclePad pad) {
        int h = pad.size.half;
        AABB box = new AABB(
                pad.pos.getX() + 0.5 - h,
                pad.pos.getY(),
                pad.pos.getZ() + 0.5 - h,
                pad.pos.getX() + 0.5 + h,
                pad.pos.getY() + 1 + pad.size.height,
                pad.pos.getZ() + 0.5 + h);
        List<Entity> found = level.getEntities((Entity) null, box, VehiclePadService::blocksPad);
        return !found.isEmpty();
    }

    /** Занимают площадку игроки (не творческий/наблюдатель) и техника (MISC: машины, лодки); мобы и предметы — нет. */
    private static boolean blocksPad(Entity e) {
        if (!e.isAlive() || e.isSpectator()) return false;
        if (e instanceof Player p) return !p.isCreative();
        if (e.getType().getCategory() != MobCategory.MISC) return false;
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
            info.blocked = pad.timer.blocked();
            infos.add(info);
        }
    }
}
