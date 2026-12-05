package com.pigeostudios.pwp.warfare.server;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.pigeostudios.pwp.warfare.data.FactionVehicleData;
import com.pigeostudios.pwp.warfare.item.VehicleMarkerItem;
import com.pigeostudios.pwp.warfare.match.TeamVisibility;
import com.pigeostudios.pwp.warfare.vehicles.Division;
import com.pigeostudios.pwp.warfare.vehicles.VehicleGuide;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.coreclient.network.data.DataRequests;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import net.minecraft.server.level.ServerPlayer;

/**
 * Справочник «Техника» в «Меню PWP» (docs/VEHICLE_GUIDE.md): весь пул техники СВОЕЙ фракции — имя, категория, id
 * сущности (клиент берёт перевод мода), кто водит, сколько у выбранной дивизии и респаун. Про врага — ничего.
 */
public final class VehicleGuideData {
    public static final String TYPE = "vehicleGuide";

    private VehicleGuideData() {}

    public static void register() {
        DataRequests.register(TYPE, new DataRequests.Handler() {
            @Override
            public CompletableFuture<JsonObject> fetch(ServerPlayer p, JsonObject q) {
                return DataRequests.empty();
            }

            @Override
            public String toJson(ServerPlayer p, JsonObject q, JsonObject r) {
                return build(p).toString();
            }
        });
    }

    static JsonObject build(ServerPlayer p) {
        WarfareWorldData data = WarfareWorldData.get(p.serverLevel());
        String team = TeamVisibility.normalize(p.getTeam() != null ? p.getTeam().getName() : null);
        JsonObject o = new JsonObject();
        o.addProperty("team", team == null ? "" : team);
        o.addProperty("training", com.pwp.api.match.GameModes.isTraining(data.match.gameMode));
        JsonArray list = new JsonArray();
        o.add("vehicles", list);
        if (team == null) return o;
        boolean blue = "BLUE".equals(team);
        Map<String, FactionVehicleData> pool =
                blue ? data.vehicles.blueFactionVehicles : data.vehicles.redFactionVehicles;
        Division d = blue ? data.vehicles.blueDivision : data.vehicles.redDivision;
        o.addProperty("faction", blue ? data.match.blueFaction : data.match.redFaction);
        o.addProperty("division", d == null ? "" : d.displayName());
        Map<String, Integer> count = new HashMap<>();
        Map<String, Integer> respawn = new HashMap<>();
        if (d != null) {
            for (Division.Entry e : d.vehicles()) {
                count.merge(e.vehicleName(), e.count(), Integer::sum);
                if (e.respawnSeconds() > 0) respawn.put(e.vehicleName(), e.respawnSeconds());
            }
        }
        for (FactionVehicleData v : new TreeMap<>(pool).values()) {
            JsonObject x = new JsonObject();
            String cat = v.category == null ? "" : v.category;
            x.addProperty("name", v.vehicleName);
            x.addProperty("display", v.displayName != null && !v.displayName.isBlank() ? v.displayName : v.vehicleName);
            x.addProperty("id", v.vehicleId == null ? "" : v.vehicleId);
            x.addProperty("category", cat);
            String marker = v.inventory.get(0).getItem() instanceof VehicleMarkerItem m ? m.getType() : "";
            x.addProperty("type", marker);
            x.addProperty(
                    "crew",
                    VehicleGuide.crewOf(VehicleGuide.kindOf(cat), marker).name());
            x.addProperty("count", d == null ? -1 : count.getOrDefault(v.vehicleName, 0));
            x.addProperty("respawn", respawn.getOrDefault(v.vehicleName, v.respawnTime));
            list.add(x);
        }
        return o;
    }
}
