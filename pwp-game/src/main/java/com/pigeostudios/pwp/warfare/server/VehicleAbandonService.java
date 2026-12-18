package com.pigeostudios.pwp.warfare.server;

import com.pigeostudios.pwp.warfare.config.WarfareConfig;
import com.pigeostudios.pwp.warfare.events.MainZoneFireGuard;
import com.pigeostudios.pwp.warfare.network.PacketHandler;
import com.pigeostudios.pwp.warfare.vehicles.VehicleAbandon;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.api.time.GameClock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

/**
 * Брошенная техника возвращается в пул ({@link VehicleAbandon}): без экипажа, без игроков (своих и врагов) в радиусе
 * {@code vehicleAbandonRadius}, вне мейнов и не у своей площадки — через {@code vehicleAbandonMinutes}. Машина убирается без потери тикетов,
 * площадка ({@link VehiclePadService}) видит пропажу и запускает таймер выезда. Машина в выгруженном чанке тоже
 * считается брошенной (там нет ни экипажа, ни своих) и не появляется при загрузке чанка ({@link #rejectReturned}). Команде — уведомление. Тик — раз в
 * секунду из {@code GameLogicEvents}, пока идёт бой.
 */
@net.minecraftforge.fml.common.Mod.EventBusSubscriber(modid = "pwpwarfare")
public final class VehicleAbandonService {
    private VehicleAbandonService() {}

    /** Машина → «брошена с» (worldTicks); в памяти — после перезапуска отсчёт начнётся заново. */
    private static final Map<UUID, Long> SINCE = new HashMap<>();
    /** Машины, о которых команду уже предупредили (сбрасывается, когда машина перестала быть брошенной). */
    private static final java.util.Set<UUID> WARNED = new java.util.HashSet<>();

    /**
     * Машины, возвращённые в пул, пока их чанк был выгружен: при загрузке не появляются (площадка уже выставила новую).
     * Значение — тик сервера возврата: запись старше {@link #UNLOADED_RETURNED_KEEP_TICKS} (дольше любого матча)
     * забывается, иначе набор рос бы на долгоживущем сервере.
     */
    private static final Map<UUID, Long> UNLOADED_RETURNED = new HashMap<>();

    private static final long UNLOADED_RETURNED_KEEP_TICKS = 20L * 60 * 60 * 3;

    /** Из {@code EntityJoinLevelEvent}: true — сущность — уже возвращённая в пул машина, в мир её не пускать. */
    public static boolean rejectReturned(Entity e) {
        return !UNLOADED_RETURNED.isEmpty() && UNLOADED_RETURNED.remove(e.getUUID()) != null;
    }

    @net.minecraftforge.eventbus.api.SubscribeEvent
    public static void onJoin(net.minecraftforge.event.entity.EntityJoinLevelEvent e) {
        if (e.getLevel().isClientSide() || !rejectReturned(e.getEntity())) return;
        Entity v = e.getEntity();
        // отменять вход загруженной с диска сущности ненадёжно — убрать следующим тиком, без тикетов и груза
        v.getServer().execute(() -> VehicleActionService.removeQuietly(v));
    }

    public static void tick(ServerLevel level, WarfareWorldData data) {
        if (!UNLOADED_RETURNED.isEmpty()) {
            long serverNow = GameClock.serverTicks(level.getServer());
            UNLOADED_RETURNED.values().removeIf(at -> serverNow - at > UNLOADED_RETURNED_KEEP_TICKS);
        }
        int seconds = WarfareConfig.VEHICLE_ABANDON_MINUTES.get() * 60;
        if (seconds <= 0) {
            SINCE.clear();
            WARNED.clear();
            return;
        }
        long limit = seconds * 20L;
        double r = WarfareConfig.VEHICLE_ABANDON_RADIUS.get();
        long now = GameClock.worldTicks(level);
        Map<UUID, Long> seen = new HashMap<>();
        for (var rec : new ArrayList<>(data.vehicles.markedVehicles)) {
            if (rec.uuid == null || rec.spawnerPos == null) continue; // вне площадок (поставлена админом) — не трогаем
            Entity e = level.getEntity(rec.uuid);
            if (e != null && !e.isAlive()) continue; // уничтожена — решит VehicleLossEvents
            // чанк выгружен (угнали на край карты, водитель вышел с сервера): там нет ни экипажа, ни своих — брошена
            boolean crewed = e != null && !e.getPassengers().isEmpty();
            // любой игрок рядом (свой или враг — идёт бой) держит машину
            boolean playersNear = e != null && playersNear(level, e, r);
            // в мейне или у своей площадки — не брошена (и загруженная: раньше машину, ждущую у площадки вне мейна,
            // убирали и площадка уходила на таймер респавна)
            boolean safe = e != null
                    ? safeSpot(data, rec, e.getX(), e.getY(), e.getZ(), e)
                    : safeSpot(data, rec, rec.x, rec.y, rec.z, null);
            long since = VehicleAbandon.since(SINCE.getOrDefault(rec.uuid, -1L), now, crewed, playersNear, safe);
            if (VehicleAbandon.step(since, now, limit) == VehicleAbandon.Action.RETURN) {
                returnToPool(level, data, rec, e);
                continue;
            }
            if (VehicleAbandon.shouldWarn(since, now, limit, WARNED.contains(rec.uuid))) {
                WARNED.add(rec.uuid);
                tellTeam(
                        level,
                        rec.team,
                        net.minecraft.network.chat.Component.translatable(
                                        "pwpwarfare.msg.vehicle.abandoned_warn",
                                        name(data, rec, e),
                                        VehicleAbandon.secondsLeft(since, now, limit))
                                .withStyle(net.minecraft.ChatFormatting.GOLD));
            }
            if (since >= 0) seen.put(rec.uuid, since);
        }
        SINCE.clear();
        SINCE.putAll(seen);
        WARNED.retainAll(seen.keySet());
    }

    /** Машина в мейне или стоит у своей площадки — не брошена; {@code e} — сущность (null — чанк выгружен). */
    private static boolean safeSpot(
            WarfareWorldData data, WarfareWorldData.VehicleRecord rec, double x, double y, double z, Entity e) {
        double dx = x - (rec.spawnerPos.getX() + 0.5), dz = z - (rec.spawnerPos.getZ() + 0.5);
        if (VehicleAbandon.parkedAtPad(dx * dx + dz * dz)) return true;
        if (e != null) return MainZoneFireGuard.inAnyMainZone(e);
        var pos = new net.minecraft.world.phys.Vec3(x, y, z);
        for (var zone : data.structures.mainZones) if (zone.isInside(pos)) return true;
        return false;
    }

    private static boolean playersNear(ServerLevel level, Entity vehicle, double r) {
        double r2 = r * r;
        for (ServerPlayer p : level.players()) {
            if (p.isSpectator() || !p.isAlive() || p.getTeam() == null) continue;
            if (p.distanceToSqr(vehicle) <= r2) return true;
        }
        return false;
    }

    private static void returnToPool(
            ServerLevel level, WarfareWorldData data, WarfareWorldData.VehicleRecord rec, Entity e) {
        data.vehicles.markedVehicles.removeIf(v -> v.uuid.equals(rec.uuid));
        data.removeApprovedDrivers(rec.uuid);
        if (e != null) VehicleActionService.removeQuietly(e); // без тикетов и без высыпанного груза
        else UNLOADED_RETURNED.put(rec.uuid, GameClock.serverTicks(level.getServer())); // уберётся в onJoin
        data.setDirty();
        PacketHandler.sendToAllClients(level, data);
        tellTeam(
                level,
                rec.team,
                net.minecraft.network.chat.Component.translatable(
                                "pwpwarfare.msg.vehicle.abandoned_returned",
                                name(data, rec, e),
                                WarfareConfig.VEHICLE_ABANDON_MINUTES.get())
                        .withStyle(net.minecraft.ChatFormatting.YELLOW));
    }

    /**
     * Имя машины в сообщении: перевод сущности (клиент переведёт на своём языке) → подпись пула площадки → тип метки.
     * Ключ пула игроку не показывается (как {@code VehicleNames} на клиенте).
     */
    private static net.minecraft.network.chat.Component name(
            WarfareWorldData data, WarfareWorldData.VehicleRecord rec, Entity e) {
        if (e != null) return e.getType().getDescription();
        var pad = rec.spawnerPos == null ? null : data.vehicles.padAt(rec.spawnerPos);
        if (pad != null && pad.hasVehicle()) {
            var rl = net.minecraft.resources.ResourceLocation.tryParse(pad.vehicleId.trim());
            // у ENTITY_TYPES есть значение по умолчанию (свинья): неизвестный id — только через containsKey
            if (rl != null && net.minecraftforge.registries.ForgeRegistries.ENTITY_TYPES.containsKey(rl)) {
                var type = net.minecraftforge.registries.ForgeRegistries.ENTITY_TYPES.getValue(rl);
                if (type != null) return type.getDescription();
            }
            if (!pad.displayName.isBlank()) return net.minecraft.network.chat.Component.literal(pad.displayName);
        }
        return net.minecraft.network.chat.Component.literal(rec.type != null && !rec.type.isEmpty() ? rec.type : "?");
    }

    /** Строка о делах команды — своим и модератору-наблюдателю ({@link PacketHandler#tellTeam}). */
    private static void tellTeam(ServerLevel level, String team, net.minecraft.network.chat.Component msg) {
        if (team == null || team.isEmpty()) return;
        PacketHandler.tellTeam(level.getServer(), team, msg);
    }
}
