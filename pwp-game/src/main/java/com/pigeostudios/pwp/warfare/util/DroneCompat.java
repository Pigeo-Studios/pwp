package com.pigeostudios.pwp.warfare.util;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;

// Обёртки над публичным API uncomplicated-fpv / SuperbWarfare. Прямых
// ссылок на их классы в игровом коде нет — только здесь, и все вызовы
// защищены instanceof: если мод не загружен — ничего не падает, дрон
// просто спавнится без лоаута.
public final class DroneCompat {
    private DroneCompat() {}

    /** Сущность мода дронов (FPV, Mavic, Шахед, РЭБ) — по неймспейсу типа, без ссылок на классы. */
    public static boolean isDroneModEntity(Entity e) {
        var key = net.minecraftforge.registries.ForgeRegistries.ENTITY_TYPES.getKey(e.getType());
        return key != null && "uncomplicatedfpv".equals(key.getNamespace());
    }

    /**
     * Хозяин дрона: метка установки PWP ({@code DRONE_OWNER}) или владелец Шахеда; null — неизвестен.
     */
    public static java.util.UUID ownerOf(Entity e) {
        if (e instanceof ru.lavafrai.uncomplicatedfpv.entity.Shahed136Entity shahed && shahed.getOwnerUUID() != null) {
            return shahed.getOwnerUUID();
        }
        var d = com.pigeostudios.pwp.warfare.data.state.WarfareData.of(e);
        if (!d.contains(com.pigeostudios.pwp.warfare.data.state.WarfareKeys.DRONE_OWNER)) return null;
        try {
            return java.util.UUID.fromString(
                    d.getString(com.pigeostudios.pwp.warfare.data.state.WarfareKeys.DRONE_OWNER));
        } catch (IllegalArgumentException ex) {
            // битая метка — хозяина нет, дрон как ничейный
            com.pwp.api.util.LogOnce.warn(
                    org.slf4j.LoggerFactory.getLogger(DroneCompat.class),
                    "drone-owner",
                    "Битая метка хозяина дрона",
                    ex);
            return null;
        }
    }

    /** Зарядить дрон боеприпасом через штатный UFPV-механизм (fake-player). */
    public static void quickLoadAttachment(Entity drone, ItemStack stack) {
        if (drone instanceof ru.lavafrai.uncomplicatedfpv.entity.AddonDroneEntity addon) {
            addon.quickLoadAttachment(stack);
        }
    }

    /** Полная энергия при спавне (SBW-совместимые дроны). */
    public static void setEnergyFull(Entity drone) {
        if (drone instanceof com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity vehicle) {
            ru.lavafrai.uncomplicatedfpv.compat.SbwVehicleCompat.setEnergy(vehicle, vehicle.getMaxEnergy());
        }
    }

    /** Дрон под активным управлением (монитор привязан). */
    public static boolean isControlled(Entity drone) {
        if (drone instanceof com.atsuishio.superbwarfare.entity.vehicle.DroneEntity de) {
            String c = de.getEntityData().get(com.atsuishio.superbwarfare.entity.vehicle.DroneEntity.CONTROLLER);
            return c != null && !c.isEmpty() && !c.equals("undefined") && !c.equals("none");
        }
        return false;
    }

    /**
     * Привязать монитор из инвентаря к дрону сам (без ПКМ монитором). Итог — имя
     * {@code AddonDroneEntity.MonitorLink}: LINKED, NO_MONITOR, MONITOR_BUSY, DRONE_BUSY; не дрон мода — NO_MONITOR.
     */
    public static String autoLinkMonitor(Entity drone, net.minecraft.server.level.ServerPlayer player) {
        if (drone instanceof ru.lavafrai.uncomplicatedfpv.entity.AddonDroneEntity addon) {
            return addon.autoLinkMonitor(player).name();
        }
        return "NO_MONITOR";
    }

    /** Оператор сейчас управляет дроном через монитор (не просто держит его привязанным). */
    public static boolean isPiloted(Entity drone) {
        return drone instanceof ru.lavafrai.uncomplicatedfpv.entity.AddonDroneEntity addon && addon.isBeingPiloted();
    }

    /** Принудительный обрыв связи: монитор дисконнектится, дрон в fail-safe. */
    public static void forceSignalLoss(Entity drone) {
        if (drone instanceof ru.lavafrai.uncomplicatedfpv.entity.AddonDroneEntity addon) {
            addon.handleSignalLoss(null);
        }
    }

    /**
     * Мавик полностью заряжен? (ammo >= maxAmmo из UFPV-синчера).
     * Если заряд неизвестен (мод не загружен / accessor пустой) — false,
     * чтобы не блокировать перезарядку ложным отказом.
     */
    public static boolean isFullyLoaded(Entity drone) {
        if (drone instanceof ru.lavafrai.uncomplicatedfpv.entity.AddonDroneEntity addon) {
            try {
                var data = addon.getEntityData();
                Integer ammo = data.get(ru.lavafrai.uncomplicatedfpv.entity.AddonDroneEntity.getAmmoAccessor());
                Integer max = data.get(ru.lavafrai.uncomplicatedfpv.entity.AddonDroneEntity.getMaxAmmoAccessor());
                if (ammo == null || max == null || max <= 0) return false;
                return ammo >= max;
            } catch (Throwable t) {
                return false;
            }
        }
        return false;
    }
}
