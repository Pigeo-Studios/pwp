package com.pigeostudios.pwp.warfare.server;

import com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity;
import com.pigeostudios.pwp.warfare.vehicles.FieldRepair;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.api.util.PlayerFeedback;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

/**
 * Полевой ремонт ключом SBW ({@code superbwarfare:repair_tool}) с потолком по категории машины ({@link FieldRepair}):
 * миксин {@code SbwRepairToolCapMixin} подменяет {@code VehicleEntity.heal} в выстреле ключа. Станция техники чинит
 * своим путём ({@code setHealth}) и потолка не знает.
 */
public final class FieldRepairService {
    private FieldRepairService() {}

    /** Полечить машину ключом с потолком; упёрлись — отказ с причиной стрелку. */
    public static void heal(VehicleEntity v, float amount, Entity shooter) {
        if (!(v.level() instanceof ServerLevel level)) {
            v.heal(amount);
            return;
        }
        // остов не чинят (docs/rules/vehicles.md): ключ поднимал ему здоровье, хотя потеря уже учтена и метки нет
        if (com.pigeostudios.pwp.warfare.events.VehicleLossEvents.isWreck(v)) {
            if (shooter instanceof ServerPlayer p) PlayerFeedback.deny(p, "pwpwarfare.vehicle_menu.error.wreck");
            return;
        }
        String category = category(level, v);
        float allowed = FieldRepair.allowed(category, v.getHealth(), v.getMaxHealth(), amount);
        if (allowed > 0) v.heal(allowed);
        if (shooter instanceof ServerPlayer p && FieldRepair.capped(category, v.getHealth(), v.getMaxHealth())) {
            PlayerFeedback.deny(p, "pwpwarfare.repair.field_cap", FieldRepair.capPercent(category));
        }
    }

    /** Категория пула машины ("" — не машина PWP: без потолка). */
    static String category(ServerLevel level, Entity v) {
        for (var rec : WarfareWorldData.get(level).vehicles.markedVehicles) {
            if (v.getUUID().equals(rec.uuid)) return rec.category == null ? "" : rec.category;
        }
        return "";
    }
}
