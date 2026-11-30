package com.pigeostudios.pwp.warfare.world;

import com.pigeostudios.pwp.warfare.data.FactionVehicleData;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData.*;
import java.util.*;
import net.minecraft.nbt.*;

/** Техника: отмеченная техника, спавнеры, допущенные водители, слоты спавнеров из map_config, пулы техники фракций. Часть {@link WarfareWorldData}. */
public final class VehicleRegistry {
    public List<WarfareWorldData.VehicleRecord> markedVehicles = new ArrayList<>();
    public final List<WarfareWorldData.SpawnerInfo> spawnerInfos = new java.util.concurrent.CopyOnWriteArrayList<>();
    public Map<UUID, Set<UUID>> approvedDrivers = new HashMap<>();
    public Map<String, FactionVehicleData> blueFactionVehicles = new HashMap<>();
    public Map<String, FactionVehicleData> redFactionVehicles = new HashMap<>();
    public List<ConfigVehicleSpawner> configVehicleSpawners = new ArrayList<>();
    /** Дивизии фракций команд из core-service (этап 6 ROADMAP); в NBT не пишутся — приходят вместе с пулом. */
    public List<com.pigeostudios.pwp.warfare.vehicles.Division> blueDivisions = new ArrayList<>();

    public List<com.pigeostudios.pwp.warfare.vehicles.Division> redDivisions = new ArrayList<>();
    /** Выбранная дивизия команды; null — прежний общий пул фракции. */
    public com.pigeostudios.pwp.warfare.vehicles.Division blueDivision;

    public com.pigeostudios.pwp.warfare.vehicles.Division redDivision;
    public List<ConfigVehicleSpawner> pendingVehicleSpawners = new ArrayList<>();
    /**
     * Площадки техники (этап 16b) по позиции слота: машина, таймер, БК. В NBT не пишутся — строятся из map_config и
     * пула при каждом старте/смене раскладки (как {@link #configVehicleSpawners}).
     */
    public final Map<net.minecraft.core.BlockPos, VehiclePad> pads = new LinkedHashMap<>();

    /** Площадка слота по позиции; null — нет (тогда смотрят старый блок-спавнер). */
    public VehiclePad padAt(net.minecraft.core.BlockPos pos) {
        return pos == null ? null : pads.get(pos);
    }

    /**
     * Есть ли у команды логистика в этом матче — площадка с машиной снабжения ({@code SmallModeRules.teamHasLogistics}):
     * от этого зависит, нужен ли грузовик для радио ФОБа и стартовый запас ФОБа. Категория — из пула, без неё — по
     * маркеру машины.
     */
    public boolean teamHasLogistics(String team) {
        List<String> categories = new ArrayList<>();
        for (VehiclePad pad : pads.values()) {
            if (!pad.team.equalsIgnoreCase(team) || !pad.hasVehicle()) continue;
            categories.add(
                    pad.category == null || pad.category.isBlank()
                            ? com.pigeostudios.pwp.warfare.vehicles.VehicleCategory.ofLegacyType(pad.markerType())
                            : pad.category);
        }
        return com.pigeostudios.pwp.warfare.match.SmallModeRules.teamHasLogistics(categories);
    }

    /** Пишет свои ключи в корень тега WarfareWorldData (формат прежний). */
    public void save(CompoundTag tag) {
        ListTag vehicleList = new ListTag();

        for (WarfareWorldData.VehicleRecord v : this.markedVehicles) {
            vehicleList.add(v.save());
        }

        tag.put("MarkedVehicles", vehicleList);
    }

    /** Читает свои ключи из корня тега WarfareWorldData. */
    public void load(CompoundTag tag) {
        if (tag.contains("MarkedVehicles")) {
            ListTag list = tag.getList("MarkedVehicles", 10);

            for (int i = 0; i < list.size(); i++) {
                this.markedVehicles.add(WarfareWorldData.VehicleRecord.load(list.getCompound(i)));
            }
        }
    }
}
