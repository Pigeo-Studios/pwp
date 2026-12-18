package com.pigeostudios.pwp.warfare.server;

import com.pigeostudios.pwp.warfare.data.state.WarfareData;
import com.pigeostudios.pwp.warfare.data.state.WarfareKeys;
import com.pigeostudios.pwp.warfare.item.SupplyTruckMarkerItem;
import com.pigeostudios.pwp.warfare.item.VehicleMarkerItem;
import com.pigeostudios.pwp.warfare.network.PacketHandler;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.api.time.GameClock;
import java.util.function.IntFunction;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.items.IItemHandlerModifiable;
import net.minecraftforge.registries.ForgeRegistries;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Выставить машину слота: сущность, ключи PWP (команда, тип, штраф, грузовик снабжения), запись на карте, БК из слотов
 * 1–32. Общее у площадки техники (этап 16b) и старого блока-спавнера, чтобы оба спавнили одинаково.
 */
public final class VehicleSpawning {
    private static final Logger LOG = LoggerFactory.getLogger("PWP/VehicleSpawning");

    private VehicleSpawning() {}

    /** Скин машины SBW/FCP по SkinId; неизвестный id SBW сам заменит первым скином машины. */
    static void applySkin(Entity entity, String skin) {
        if (skin == null || skin.isBlank()) return;
        if (entity instanceof com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity v) {
            try {
                v.setSkinId(skin.trim());
            } catch (RuntimeException | LinkageError e) {
                LOG.warn("Скин «{}» не ставится на {}", skin, entity.getType(), e);
            }
        }
    }

    /**
     * @param origin позиция площадки/блока: по ней машина привязана к слоту ({@code SPAWNER_POS}, запись на карте)
     * @param inv слоты 0–32 (0 — маркер)
     * @param category категория пула для значка на карте ("" — нет)
     * @return машина или null (нет id / сущности)
     */
    public static Entity spawn(
            ServerLevel level,
            BlockPos origin,
            float yaw,
            String vehicleId,
            IntFunction<ItemStack> inv,
            String category) {
        return spawn(level, origin, yaw, vehicleId, inv, category, "");
    }

    /** То же со скином: {@code skin} — SkinId SBW/FCP ("" — скин машины по умолчанию). */
    public static Entity spawn(
            ServerLevel level,
            BlockPos origin,
            float yaw,
            String vehicleId,
            IntFunction<ItemStack> inv,
            String category,
            String skin) {
        if (vehicleId == null || vehicleId.isBlank()) return null;
        ResourceLocation resLoc = ResourceLocation.tryParse(vehicleId.trim());
        EntityType<?> type = resLoc == null ? null : ForgeRegistries.ENTITY_TYPES.getValue(resLoc);
        Entity entity = type == null ? null : type.create(level);
        if (entity == null) {
            LOG.warn("Машина «{}» на {} не создаётся (нет такой сущности)", vehicleId, origin);
            return null;
        }
        entity.setPos(origin.getX() + 0.5, origin.getY() + 1.5, origin.getZ() + 0.5);
        WarfareData.of(entity).putLong(WarfareKeys.SPAWNER_POS, origin.asLong());
        entity.setYRot(yaw);
        entity.setYHeadRot(yaw);
        applySkin(entity, skin);
        String vTeam = "NEUTRAL";
        String vType = "DEFAULT";
        int penalty = 0;
        int maxMats = 0;
        ItemStack modifierStack = inv.apply(0);
        if (!modifierStack.isEmpty()) {
            if (modifierStack.getItem() instanceof VehicleMarkerItem marker) {
                vTeam = marker.getTeam();
                vType = marker.getType();
                penalty = marker.getPenalty();
                maxMats = marker.getMaxMats();
            } else if (modifierStack.getItem() instanceof SupplyTruckMarkerItem supply) {
                vTeam = supply.getTeam();
                vType = supply.getVehicleType();
                penalty = supply.getPenalty();
                maxMats = supply.getMaxMats();
                LogisticsService.initTruck(entity);
                maxMats = 0; // запас грузовика задаёт LogisticsService
            }
        }
        WarfareData.of(entity).putString(WarfareKeys.VEHICLE_TEAM, vTeam);
        WarfareData.of(entity).putString(WarfareKeys.VEHICLE_TYPE, vType);
        WarfareData.of(entity).putBoolean(WarfareKeys.FRESH_VEHICLE, true);
        WarfareData.of(entity).putInt(WarfareKeys.TICKET_PENALTY, penalty);
        if (maxMats > 0) {
            WarfareData.of(entity).putInt(WarfareKeys.VEHICLE_MAX_MATS, maxMats);
            WarfareData.of(entity).putInt(WarfareKeys.VEHICLE_MATS, maxMats);
        }

        ListTag loadoutTag = new ListTag();
        for (int i = 0; i < 32; i++) {
            ItemStack contentStack = inv.apply(i + 1);
            if (contentStack.isEmpty()) continue;
            CompoundTag itemTag = new CompoundTag();
            itemTag.putByte("Slot", (byte) i);
            contentStack.save(itemTag);
            loadoutTag.add(itemTag);
        }
        WarfareData.of(entity).put(WarfareKeys.INITIAL_LOADOUT, loadoutTag);

        WarfareWorldData worldData = WarfareWorldData.get(level);
        worldData.vehicles.markedVehicles.removeIf(v -> v.spawnerPos != null && v.spawnerPos.equals(origin));
        WarfareWorldData.VehicleRecord record = new WarfareWorldData.VehicleRecord(
                entity.getUUID(),
                vTeam,
                vType,
                entity.getX(),
                entity.getY(),
                entity.getZ(),
                entity.getYRot(),
                origin,
                penalty);
        record.category = category == null ? "" : category;
        worldData.vehicles.markedVehicles.add(record);
        worldData.setDirty();
        PacketHandler.sendToAllClients(level, worldData);
        entity.getCapability(ForgeCapabilities.ITEM_HANDLER).ifPresent(handler -> {
            // Не больше слотов, чем у самой техники: у части машин 9 слотов,
            // запись в слот 9+ — ArrayIndexOutOfBounds и краш сервера (16.11.2026).
            int slots = Math.min(32, handler.getSlots());
            for (int i = 0; i < slots; i++) {
                ItemStack contentStack = inv.apply(i + 1);
                if (!contentStack.isEmpty() && handler instanceof IItemHandlerModifiable modifiable) {
                    modifiable.setStackInSlot(i, contentStack.copy());
                }
            }
        });
        if (entity instanceof LivingEntity living) {
            living.setHealth(living.getMaxHealth());
        }
        WarfareData.of(entity).putLong(WarfareKeys.SPAWN_GRACE_TICK, GameClock.worldTicks(level));
        if (!level.addFreshEntity(entity)) {
            // вход в мир отменён (событие входа, повтор UUID): без отката запись «машина цела» держала бы площадку
            // занятой до возврата «брошенной» (10 мин), а на карте висела бы несуществующая машина
            worldData.vehicles.markedVehicles.remove(record);
            worldData.setDirty();
            PacketHandler.sendToAllClients(level, worldData);
            LOG.warn("Машина «{}» на {} не вошла в мир (вход отменён)", vehicleId, origin);
            return null;
        }
        return entity;
    }
}
