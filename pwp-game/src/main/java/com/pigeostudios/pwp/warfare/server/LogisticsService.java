package com.pigeostudios.pwp.warfare.server;

import com.pigeostudios.pwp.warfare.block.HubBlockEntity;
import com.pigeostudios.pwp.warfare.build.TruckSupply;
import com.pigeostudios.pwp.warfare.config.WarfareConfig;
import com.pigeostudios.pwp.warfare.data.state.WarfareData;
import com.pigeostudios.pwp.warfare.data.state.WarfareKeys;
import com.pigeostudios.pwp.warfare.events.MainZoneFireGuard;
import com.pigeostudios.pwp.warfare.util.PlayerFeedback;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

/**
 * Логистика как в Squad — единственная точка: у грузовика снабжения один бак стройки и боеприпасов
 * ({@link WarfareKeys#VEHICLE_BUILD} + {@link WarfareKeys#VEHICLE_MATS} ≤ {@link WarfareKeys#VEHICLE_MAX_MATS}),
 * выгрузка в свой ФОБ и загрузка (мейн — бесплатно, ФОБ — перенос) — пункты меню техники (J), правила —
 * {@link TruckSupply}. Раньше грузовик сбрасывал ящики (стройки или патронов), ящики служили мини-ФОБом и бесплатно
 * чинили технику.
 */
public final class LogisticsService {
    private LogisticsService() {}

    /** Сделать машину логистической: ёмкость из конфига, запас пополам. */
    public static void initTruck(Entity v) {
        WarfareData d = WarfareData.of(v);
        int cap = WarfareConfig.SUPPLY_TRUCK_CAPACITY.get();
        d.putBoolean(WarfareKeys.IS_SUPPLY_TRUCK, true);
        d.putInt(WarfareKeys.VEHICLE_MAX_MATS, cap);
        d.putInt(WarfareKeys.VEHICLE_BUILD, TruckSupply.half(cap));
        d.putInt(WarfareKeys.VEHICLE_MATS, TruckSupply.half(cap));
    }

    public static boolean isTruck(Entity v) {
        return WarfareData.of(v).getBoolean(WarfareKeys.IS_SUPPLY_TRUCK);
    }

    public static int build(Entity v) {
        return WarfareData.of(v).getInt(WarfareKeys.VEHICLE_BUILD);
    }

    public static int ammo(Entity v) {
        return WarfareData.of(v).getInt(WarfareKeys.VEHICLE_MATS);
    }

    public static int capacity(Entity v) {
        return WarfareData.of(v).getInt(WarfareKeys.VEHICLE_MAX_MATS);
    }

    /** Загрузка на мейне: расклад, который выбрал игрок ({@code buildPercent} — доля стройки). */
    public static void loadSplit(ServerPlayer p, Entity v, int buildPercent) {
        if (!isTruck(v)) return;
        if (!MainZoneFireGuard.inAnyMainZone(v)) {
            PlayerFeedback.deny(p, "pwpwarfare.msg.logistics.split_main_only");
            return;
        }
        int cap = capacity(v);
        int b = TruckSupply.splitBuild(cap, buildPercent);
        WarfareData.of(v).putInt(WarfareKeys.VEHICLE_BUILD, b);
        WarfareData.of(v).putInt(WarfareKeys.VEHICLE_MATS, cap - b);
        PlayerFeedback.info(p, "pwpwarfare.msg.logistics.loaded_split", b, cap - b);
    }

    /** Выгрузить в ФОБ всё: стройку и боеприпасы. */
    public static void unloadAll(ServerPlayer p, Entity v) {
        transfer(p, v, true, true);
        transfer(p, v, false, true);
    }

    /** Ближайший построенный ФОБ своей команды в радиусе стройки от машины; null — нет. */
    public static HubBlockEntity nearbyFob(ServerLevel level, Entity v, String team) {
        WarfareWorldData data = WarfareWorldData.get(level);
        double r = WarfareConfig.HUB_BUILD_RADIUS.get();
        String dim = level.dimension().location().toString();
        HubBlockEntity best = null;
        double bestD = r * r;
        for (WarfareWorldData.HubInfo h : data.structures.hubs) {
            if (!h.constructed || !team.equalsIgnoreCase(h.team) || !dim.equals(h.dimension)) continue;
            double d = h.pos.getCenter().distanceToSqr(v.position());
            if (d <= bestD && level.getBlockEntity(h.pos) instanceof HubBlockEntity hub) {
                best = hub;
                bestD = d;
            }
        }
        return best;
    }

    /** Что можно сделать с грузовиком здесь: [выгрузить, загрузить с ФОБа, загрузить на мейне]. */
    public static boolean[] context(ServerLevel level, Entity v, String team) {
        boolean main = MainZoneFireGuard.inAnyMainZone(v);
        boolean fob = nearbyFob(level, v, team) != null;
        return new boolean[] {fob, fob, main};
    }

    /**
     * Выгрузить / загрузить один шаг. {@code buildPool} — стройка (иначе боеприпасы), {@code unload} — в ФОБ (иначе
     * в машину).
     */
    public static void transfer(ServerPlayer p, Entity v, boolean buildPool, boolean unload) {
        if (!isTruck(v)) return;
        ServerLevel level = p.serverLevel();
        String team = WarfareData.of(v).getString(WarfareKeys.VEHICLE_TEAM);
        HubBlockEntity fob = nearbyFob(level, v, team);
        boolean main = MainZoneFireGuard.inAnyMainZone(v);
        var key = buildPool ? WarfareKeys.VEHICLE_BUILD : WarfareKeys.VEHICLE_MATS;
        WarfareData d = WarfareData.of(v);
        if (unload) {
            if (fob == null) {
                PlayerFeedback.deny(p, "pwpwarfare.msg.logistics.no_fob");
                return;
            }
            int pool = buildPool ? fob.getMaterials() : fob.getAmmo();
            int n = TruckSupply.unload(d.getInt(key), pool);
            if (n <= 0) {
                PlayerFeedback.deny(
                        p, d.getInt(key) <= 0 ? "pwpwarfare.msg.logistics.empty" : "pwpwarfare.msg.logistics.fob_full");
                return;
            }
            d.putInt(key, d.getInt(key) - n);
            if (buildPool) fob.addMaterials(n);
            else fob.addAmmo(n);
            PlayerFeedback.info(
                    p,
                    buildPool ? "pwpwarfare.msg.logistics.unloaded_build" : "pwpwarfare.msg.logistics.unloaded_ammo",
                    n);
            return;
        }
        int available;
        if (main) available = Integer.MAX_VALUE;
        else if (fob != null) available = buildPool ? fob.getMaterials() : fob.getAmmo();
        else {
            PlayerFeedback.deny(p, "pwpwarfare.msg.logistics.no_source");
            return;
        }
        int n = TruckSupply.load(build(v), ammo(v), capacity(v), available);
        if (n <= 0) {
            PlayerFeedback.deny(p, "pwpwarfare.msg.logistics.truck_full");
            return;
        }
        d.putInt(key, d.getInt(key) + n);
        if (!main && fob != null) {
            if (buildPool) fob.consumeMaterials(n);
            else fob.consumeAmmo(n);
        }
        PlayerFeedback.info(
                p, buildPool ? "pwpwarfare.msg.logistics.loaded_build" : "pwpwarfare.msg.logistics.loaded_ammo", n);
    }
}
