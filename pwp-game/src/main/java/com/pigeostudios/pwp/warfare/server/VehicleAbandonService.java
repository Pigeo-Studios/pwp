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
 * Брошенная техника возвращается в пул ({@link VehicleAbandon}): без экипажа, без своих в радиусе
 * {@code vehicleAbandonRadius}, вне мейнов — через {@code vehicleAbandonSeconds}. Машина убирается без потери тикетов,
 * площадка ({@link VehiclePadService}) видит пропажу и запускает таймер выезда. Команде — уведомление. Тик — раз в
 * секунду из {@code GameLogicEvents}, пока идёт бой.
 */
public final class VehicleAbandonService {
    private VehicleAbandonService() {}

    /** Машина → «брошена с» (worldTicks); в памяти — после перезапуска отсчёт начнётся заново. */
    private static final Map<UUID, Long> SINCE = new HashMap<>();
    /** Машины, о которых команду уже предупредили (сбрасывается, когда машина перестала быть брошенной). */
    private static final java.util.Set<UUID> WARNED = new java.util.HashSet<>();

    public static void tick(ServerLevel level, WarfareWorldData data) {
        int seconds = WarfareConfig.VEHICLE_ABANDON_SECONDS.get();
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
            if (e == null || !e.isAlive()) continue; // чанк не загружен или уже уничтожена — решит VehicleLossEvents
            boolean crewed = !e.getPassengers().isEmpty();
            boolean friendlyNear = friendlyNear(level, e, rec.team, r);
            boolean inMain = MainZoneFireGuard.inAnyMainZone(e);
            long since = VehicleAbandon.since(SINCE.getOrDefault(rec.uuid, -1L), now, crewed, friendlyNear, inMain);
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
                                        kind(rec),
                                        VehicleAbandon.secondsLeft(since, now, limit))
                                .withStyle(net.minecraft.ChatFormatting.GOLD));
            }
            if (since >= 0) seen.put(rec.uuid, since);
        }
        SINCE.clear();
        SINCE.putAll(seen);
        WARNED.retainAll(seen.keySet());
    }

    private static boolean friendlyNear(ServerLevel level, Entity vehicle, String team, double r) {
        double r2 = r * r;
        for (ServerPlayer p : level.players()) {
            if (p.isSpectator() || !p.isAlive() || p.getTeam() == null) continue;
            if (!p.getTeam().getName().equalsIgnoreCase(team)) continue;
            if (p.distanceToSqr(vehicle) <= r2) return true;
        }
        return false;
    }

    private static void returnToPool(
            ServerLevel level, WarfareWorldData data, WarfareWorldData.VehicleRecord rec, Entity e) {
        data.vehicles.markedVehicles.removeIf(v -> v.uuid.equals(rec.uuid));
        data.removeApprovedDrivers(rec.uuid);
        e.discard();
        data.setDirty();
        PacketHandler.sendToAllClients(level, data);
        tellTeam(
                level,
                rec.team,
                net.minecraft.network.chat.Component.translatable(
                                "pwpwarfare.msg.vehicle.abandoned_returned",
                                kind(rec),
                                WarfareConfig.VEHICLE_ABANDON_SECONDS.get())
                        .withStyle(net.minecraft.ChatFormatting.YELLOW));
    }

    private static String kind(WarfareWorldData.VehicleRecord rec) {
        return rec.type != null && !rec.type.isEmpty() ? rec.type : "?";
    }

    private static void tellTeam(ServerLevel level, String team, net.minecraft.network.chat.Component msg) {
        for (ServerPlayer p : new ArrayList<>(level.players())) {
            if (p.getTeam() != null && p.getTeam().getName().equalsIgnoreCase(team)) p.sendSystemMessage(msg);
        }
    }
}
