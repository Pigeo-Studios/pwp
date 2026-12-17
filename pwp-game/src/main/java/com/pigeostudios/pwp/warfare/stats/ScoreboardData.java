package com.pigeostudios.pwp.warfare.stats;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.pigeostudios.pwp.warfare.data.state.WarfareData;
import com.pigeostudios.pwp.warfare.data.state.WarfareKeys;
import com.pigeostudios.pwp.warfare.match.ScoreRules;
import com.pigeostudios.pwp.warfare.match.TeamVisibility;
import com.pigeostudios.pwp.warfare.network.PacketHandler;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.coreclient.network.data.DataRequests;
import java.util.concurrent.CompletableFuture;
import net.minecraft.server.level.ServerPlayer;

/**
 * Табло по тильде (этап 15 ROADMAP): своя команда — по отрядам, с ролью, K/D, оживлениями, помощью, очками
 * ({@link ScoreRules}) и пингом; чужая — только ники и пинг. Очки, отряды и роли врага и его тикеты — разведданные,
 * на клиент не уходят. Видимость — {@link TeamVisibility}: модератор-наблюдатель видит обе команды полностью.
 * {@code me} — личный вклад зрителя (захваты, техника, логистика, лечение). Тип данных {@code scoreboard}. Титул и
 * нашивка (этап 8, {@code CosmeticLooks}) — только в подробностях, т.е. своей команде, как ники в мире.
 */
public final class ScoreboardData {
    public static final String TYPE = "scoreboard";

    private ScoreboardData() {}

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

    static JsonObject build(ServerPlayer viewer) {
        WarfareWorldData data = WarfareWorldData.get(viewer.serverLevel());
        String key = PacketHandler.viewerKey(viewer);
        JsonObject o = new JsonObject();
        o.addProperty("mode", data.match.gameMode == null ? "aas" : data.match.gameMode);
        o.addProperty("blueFaction", data.match.blueFaction == null ? "" : data.match.blueFaction);
        o.addProperty("redFaction", data.match.redFaction == null ? "" : data.match.redFaction);
        o.addProperty("map", data.match.currentMapImage == null ? "" : data.match.currentMapImage);
        // тикеты — только свои (модератору-наблюдателю — обе команды)
        if (TeamVisibility.visible("BLUE", key)) o.addProperty("blueTickets", data.match.blueTickets);
        if (TeamVisibility.visible("RED", key)) o.addProperty("redTickets", data.match.redTickets);
        o.addProperty("viewer", key);
        JsonArray blue = new JsonArray();
        JsonArray red = new JsonArray();
        var stats = MatchStatsTracker.get();
        for (ServerPlayer p : viewer.server.getPlayerList().getPlayers()) {
            String team = p.getTeam() == null ? "" : p.getTeam().getName().toUpperCase(java.util.Locale.ROOT);
            if (!team.equals("BLUE") && !team.equals("RED")) continue;
            boolean full = TeamVisibility.visible(team, key);
            PlayerMatchStats s = stats.isActive() ? stats.getAllPlayers().get(p.getStringUUID()) : null;
            JsonObject e = new JsonObject();
            e.addProperty("name", p.getGameProfile().getName());
            e.addProperty("ping", p.latency);
            // тег клана — обеим командам, как в Squad (ник врага в Tab и так виден)
            String clan = com.pwp.coreserver.social.ClanService.tagOf(p.getUUID());
            if (clan != null) {
                e.addProperty("clan", clan);
                e.addProperty("clanColor", com.pwp.coreserver.social.ClanService.colorOf(p.getUUID()));
            }
            if (full) {
                e.addProperty("score", s == null ? 0 : s.score()); // одна формула ScoreRules — как в итогах
                int squadId = WarfareData.of(p).getInt(WarfareKeys.SQUAD_ID);
                WarfareWorldData.Squad squad = null;
                for (var sq : data.squadRegistry.squads) {
                    if (sq.id == squadId && sq.team.equalsIgnoreCase(team)) squad = sq;
                }
                e.addProperty("squadId", squad == null ? 0 : squad.id);
                e.addProperty("squad", squad == null ? "" : squad.name);
                e.addProperty("leader", squad != null && squad.leader.equals(p.getScoreboardName()));
                e.addProperty("role", WarfareData.of(p).getString(WarfareKeys.CURRENT_KIT));
                e.addProperty("kills", s == null ? 0 : s.kills);
                e.addProperty("deaths", s == null ? 0 : s.deaths);
                e.addProperty("revives", s == null ? 0 : s.revives);
                e.addProperty("assists", s == null ? 0 : s.assists);
                e.addProperty("downed", WarfareData.of(p).getBoolean(WarfareKeys.IS_DOWNED));
                com.pwp.cosmetics.CosmeticLooks.write(e, com.pwp.cosmetics.CosmeticLooks.of(p.getUUID()));
                com.pwp.api.security.Supporters.write(e, p.getUUID()); // значок «Поддержка PWP» (docs/SUPPORT.md)
                // ранг текущей роли (фича 9 AAS) — как титул, только своей команде
                int rank = com.pwp.api.core.PlayerRoleTime.badge(
                        p.getUUID(), WarfareData.of(p).getString(WarfareKeys.CURRENT_KIT));
                if (rank > 0) e.addProperty("rank", rank);
                // основатель в креативе — ник переливается огнём (только в подробностях, как титул)
                if (com.pwp.cosmetics.FounderService.active(p.getUUID())) e.addProperty("founder", true);
            }
            (team.equals("BLUE") ? blue : red).add(e);
        }
        o.add("BLUE", blue);
        o.add("RED", red);
        PlayerMatchStats mine = stats.isActive() ? stats.getAllPlayers().get(viewer.getStringUUID()) : null;
        if (mine != null) {
            JsonObject me = new JsonObject();
            me.addProperty("captures", mine.captures);
            me.addProperty("vehicles", mine.vehiclesDestroyed);
            me.addProperty("logistics", mine.logisticsPoints());
            me.addProperty("healing", (int) Math.round(mine.healingDone));
            o.add("me", me);
        }
        return o;
    }
}
