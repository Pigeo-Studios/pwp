package com.pigeostudios.pwp.warfare.world;

import com.pigeostudios.pwp.warfare.data.FactionVehicleData;
import com.pigeostudios.pwp.warfare.item.SupplyTruckMarkerItem;
import com.pigeostudios.pwp.warfare.item.VehicleMarkerItem;
import com.pigeostudios.pwp.warfare.vehicles.PadTimer;
import com.pigeostudios.pwp.warfare.vehicles.VehicleCategory;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.world.item.ItemStack;

/**
 * Площадка техники (этап 16b, как в Squad): позиция и курс слота карты, машина из дивизии/пула, таймер выезда. Блока в
 * мире нет — площадку ведёт {@code VehiclePadService} из {@link VehicleRegistry#pads}. Слот 0 инвентаря — маркер
 * машины (команда, тип, штраф тикетов), 1–32 — БК/груз, как у прежнего блока-спавнера.
 */
public final class VehiclePad {
    public final BlockPos pos;
    public final String team;
    /** Роль слота / категория пула (TRANSPORT, APC, …). */
    public String category;

    public final VehicleCategory.PadSize size;
    /** Ключ пула (внутренний, игроку не показывать). */
    public String vehicleName = "";

    public String vehicleId = "";
    /** Подпись пула ({@code display}) — запасное имя, если у сущности мода нет перевода. */
    public String displayName = "";
    /** SkinId скина машины ("" — по умолчанию). */
    public String skin = "";

    public float yaw;
    public int respawnSec = 60;
    public int initialSec = 60;
    public final NonNullList<ItemStack> inventory = NonNullList.withSize(33, ItemStack.EMPTY);
    public final PadTimer timer = new PadTimer();
    /** Резерв слота за отрядом команды площадки ({@code PadReserve}); 0 — нет. Снимается при выезде. */
    public int reservedSquad;

    public VehiclePad(BlockPos pos, String team, String category, VehicleCategory.PadSize size) {
        this.pos = pos;
        this.team = team;
        this.category = category == null ? "" : category;
        this.size = size;
    }

    /** Машина из пула фракции (как {@code VehicleSpawnerBlockEntity.loadDefaultsFromFactionVehicle}). */
    public void load(FactionVehicleData veh, String name) {
        vehicleName = name;
        vehicleId = veh.vehicleId == null ? "" : veh.vehicleId;
        displayName = veh.displayName == null ? "" : veh.displayName;
        skin = veh.skin == null ? "" : veh.skin;
        yaw = veh.yaw;
        respawnSec = veh.respawnTime;
        initialSec = veh.initialTime;
        if (veh.category != null && !veh.category.isEmpty()) category = veh.category;
        for (int i = 0; i < 33; i++) {
            ItemStack s = i < veh.inventory.size() ? veh.inventory.get(i) : ItemStack.EMPTY;
            inventory.set(i, s.isEmpty() ? ItemStack.EMPTY : s.copy());
        }
    }

    /** Пустая площадка: дивизия не дала машины — не спавнит. */
    public void clear() {
        vehicleName = "";
        vehicleId = "";
        displayName = "";
        timer.reset();
    }

    public boolean hasVehicle() {
        return vehicleId != null && !vehicleId.isBlank();
    }

    /** Тип по маркеру слота 0 (тип машины для правил экипажа и тикетов); нет маркера — DEFAULT. */
    public String markerType() {
        ItemStack m = inventory.get(0);
        if (m.getItem() instanceof VehicleMarkerItem marker) return marker.getType();
        if (m.getItem() instanceof SupplyTruckMarkerItem supply) return supply.getVehicleType();
        return "DEFAULT";
    }

    public int penalty() {
        ItemStack m = inventory.get(0);
        if (m.getItem() instanceof VehicleMarkerItem marker) return marker.getPenalty();
        if (m.getItem() instanceof SupplyTruckMarkerItem supply) return supply.getPenalty();
        return 0;
    }
}
