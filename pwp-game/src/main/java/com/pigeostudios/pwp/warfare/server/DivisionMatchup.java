package com.pigeostudios.pwp.warfare.server;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.pigeostudios.pwp.warfare.config.WarfareConfig;
import com.pigeostudios.pwp.warfare.data.FactionVehicleData;
import com.pigeostudios.pwp.warfare.match.TeamVisibility;
import com.pigeostudios.pwp.warfare.vehicles.Division;
import com.pigeostudios.pwp.warfare.vehicles.DivisionIcon;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.coreclient.network.data.DataRequests;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import net.minecraft.server.level.ServerPlayer;

/**
 * Экран «наша дивизия против вражеской» (фича 8 AAS) — тип данных {@link #TYPE}: обе дивизии (фракция, имя, значок,
 * техника) и параметры своей (лимит ФОБов, сброс снабжения, стартовые тикеты). Про врага — только то, что видно и в
 * Squad (фракция и состав); его тикеты и параметры клиенту не уходят (тикеты врага клиенту не уходят вообще).
 * Наблюдатель-модератор видит свою «синюю» сторону слева.
 */
public final class DivisionMatchup {
    public static final String TYPE = "divisionMatchup";

    private DivisionMatchup() {}

    public static void registerData() {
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
        String mine = TeamVisibility.normalize(p.getTeam() != null ? p.getTeam().getName() : null);
        boolean blueMine = !"RED".equals(mine);
        JsonObject o = new JsonObject();
        o.addProperty("team", mine == null ? "" : mine);
        o.addProperty("mode", data.match.gameMode == null ? "" : data.match.gameMode);
        o.add("mine", side(data, blueMine, true));
        o.add("enemy", side(data, !blueMine, false));
        return o;
    }

    private static JsonObject side(WarfareWorldData data, boolean blue, boolean own) {
        Division d = blue ? data.vehicles.blueDivision : data.vehicles.redDivision;
        Map<String, FactionVehicleData> pool =
                blue ? data.vehicles.blueFactionVehicles : data.vehicles.redFactionVehicles;
        JsonObject s = new JsonObject();
        s.addProperty("faction", blue ? data.match.blueFaction : data.match.redFaction);
        s.addProperty("division", d == null ? "" : d.displayName());
        s.addProperty("icon", d == null ? "" : DivisionIcon.of(d));
        JsonArray vehicles = new JsonArray();
        if (d != null) {
            for (Division.Entry e : d.vehicles()) {
                FactionVehicleData v = pool.get(e.vehicleName());
                JsonObject x = new JsonObject();
                x.addProperty("role", e.role());
                x.addProperty(
                        "name",
                        v != null && v.displayName != null && !v.displayName.isBlank()
                                ? v.displayName
                                : e.vehicleName());
                x.addProperty("count", e.count());
                vehicles.add(x);
            }
        }
        s.add("vehicles", vehicles);
        if (own) {
            Division.Params params = data.divisionParams(blue ? "BLUE" : "RED");
            s.addProperty("fobLimit", params.fobLimit(WarfareConfig.MAX_HUBS_PER_TEAM.get()));
            s.addProperty("supplyBonus", params.supplyBonus());
            // свои тикеты на старте боя — только своей команде
            int start = blue ? data.match.blueStartTickets : data.match.redStartTickets;
            s.addProperty("startTickets", start > 0 ? start : blue ? data.match.blueTickets : data.match.redTickets);
        }
        return s;
    }
}
