package com.pigeostudios.pwp.warfare.server;

import com.pigeostudios.pwp.warfare.block.AGSConstructionBlockEntity;
import com.pigeostudios.pwp.warfare.block.M2ConstructionBlockEntity;
import com.pigeostudios.pwp.warfare.block.MortarConstructionBlockEntity;
import com.pigeostudios.pwp.warfare.block.RebConstructionBlockEntity;
import com.pigeostudios.pwp.warfare.block.TOWConstructionBlockEntity;
import com.pigeostudios.pwp.warfare.config.WarfareConfig;
import com.pigeostudios.pwp.warfare.data.state.WarfareData;
import com.pigeostudios.pwp.warfare.data.state.WarfareKeys;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;

/**
 * Рации ФОБа нет — вместе с ней сносятся её постройки, как в Squad: станции техники, спавн-бункеры, чертежи установок и сами
 * установки (миномёт, ПТРК, РЭБ, пулемёты) своей команды в радиусе стройки. Стены, мешки и колючка остаются. То, что
 * прикрывает другая своя рация, не трогаем.
 */
public final class FobFall {
    private FobFall() {}

    /** Снести постройки команды {@code team} вокруг рации {@code radio}; сколько снесено. */
    public static int clearAround(ServerLevel level, BlockPos radio, String team) {
        if (team == null || team.isEmpty() || "NEUTRAL".equals(team)) return 0;
        int r = WarfareConfig.HUB_BUILD_RADIUS.get();
        double r2 = (double) r * r;
        WarfareWorldData data = WarfareWorldData.get(level);
        int removed = 0;

        for (WarfareWorldData.VehicleStationInfo s : new ArrayList<>(data.structures.vehicleStations)) {
            if (!team.equalsIgnoreCase(s.team) || s.pos.distSqr(radio) > r2) continue;
            if (coveredByOther(data, radio, team, s.pos, r2) || !level.isLoaded(s.pos)) continue;
            level.destroyBlock(s.pos, false);
            removed++;
        }

        // спавн-бункеры (HAB) — как станции: рации нет — бункеру не к чему подключаться
        for (WarfareWorldData.VehicleStationInfo h : new ArrayList<>(data.structures.habs)) {
            if (!team.equalsIgnoreCase(h.team) || h.pos.distSqr(radio) > r2) continue;
            if (coveredByOther(data, radio, team, h.pos, r2) || !level.isLoaded(h.pos)) continue;
            level.destroyBlock(h.pos, false);
            removed++;
        }

        // чертежи установок — блоки с сущностью: по прогруженным чанкам в радиусе
        List<BlockPos> blueprints = new ArrayList<>();
        for (int cx = (radio.getX() - r) >> 4; cx <= (radio.getX() + r) >> 4; cx++) {
            for (int cz = (radio.getZ() - r) >> 4; cz <= (radio.getZ() + r) >> 4; cz++) {
                if (!level.hasChunk(cx, cz)) continue;
                LevelChunk chunk = level.getChunk(cx, cz);
                for (BlockEntity be : chunk.getBlockEntities().values()) {
                    String owner = blueprintTeam(be);
                    if (owner == null || !team.equalsIgnoreCase(owner)) continue;
                    BlockPos p = be.getBlockPos();
                    if (p.distSqr(radio) <= r2 && !coveredByOther(data, radio, team, p, r2)) blueprints.add(p);
                }
            }
        }
        for (BlockPos p : blueprints) {
            level.destroyBlock(p, false);
            removed++;
        }

        AABB box = new AABB(radio).inflate(r);
        for (Entity e : level.getEntities((Entity) null, box, Emplacements::is)) {
            if (!team.equalsIgnoreCase(WarfareData.of(e).getString(WarfareKeys.VEHICLE_TEAM))) continue;
            BlockPos p = e.blockPosition();
            if (p.distSqr(radio) > r2 || coveredByOther(data, radio, team, p, r2)) continue;
            e.ejectPassengers();
            e.discard(); // как разбор установки лопатой (Emplacements.dig)
            removed++;
        }
        return removed;
    }

    private static boolean coveredByOther(WarfareWorldData data, BlockPos radio, String team, BlockPos p, double r2) {
        for (WarfareWorldData.HubInfo h : data.structures.hubs) {
            if (!h.pos.equals(radio) && team.equalsIgnoreCase(h.team) && h.pos.distSqr(p) <= r2) return true;
        }
        return false;
    }

    private static String blueprintTeam(BlockEntity be) {
        if (be instanceof M2ConstructionBlockEntity b) return b.getTeam();
        if (be instanceof AGSConstructionBlockEntity b) return b.getTeam();
        if (be instanceof MortarConstructionBlockEntity b) return b.getTeam();
        if (be instanceof TOWConstructionBlockEntity b) return b.getTeam();
        if (be instanceof RebConstructionBlockEntity b) return b.getTeam();
        return null;
    }
}
