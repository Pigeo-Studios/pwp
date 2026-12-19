package com.pigeostudios.pwp.warfare.server;

import com.pigeostudios.pwp.warfare.block.ModBlocks;
import com.pigeostudios.pwp.warfare.build.Structure;
import com.pigeostudios.pwp.warfare.build.StructureRules;
import com.pigeostudios.pwp.warfare.config.WarfareConfig;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.registries.ForgeRegistries;

/**
 * Факты для {@link StructureRules} (этап 17c): стройка в мейне врага и сколько таких же построек уже у ФОБа.
 * Считается только по запросу стройки (не в тике): станции — по реестру, миномёт и ПТРК — каркасы
 * (блок-сущности в чанках радиуса) плюс готовые установки SBW в том же радиусе.
 */
public final class BuildConditions {
    private BuildConditions() {}

    public static StructureRules.Facts facts(
            ServerLevel level, BlockPos pos, String team, Structure s, boolean creative) {
        return new StructureRules.Facts(inEnemyMain(level, pos, team), countNearFob(level, pos, team, s), creative);
    }

    public static boolean inEnemyMain(ServerLevel level, BlockPos pos, String team) {
        Vec3 c = Vec3.atCenterOf(pos);
        for (WarfareWorldData.MainProtectionZone z : WarfareWorldData.get(level).structures.mainZones) {
            if (!z.team.equalsIgnoreCase(team) && z.isInside(c)) return true;
        }
        return false;
    }

    /** Центр счёта — ближайший свой ФОБ в радиусе стройки, иначе сама точка (стройка от ящика). */
    static BlockPos fobCenter(ServerLevel level, BlockPos pos, String team, int radius) {
        BlockPos best = null;
        double bestD = (double) radius * radius;
        String dim = level.dimension().location().toString();
        for (WarfareWorldData.HubInfo h : WarfareWorldData.get(level).structures.hubs) {
            if (h.dimension != null && !h.dimension.equals(dim)) continue;
            if (!h.team.equalsIgnoreCase(team)) continue;
            double d = h.pos.distSqr(pos);
            if (d <= bestD) {
                bestD = d;
                best = h.pos;
            }
        }
        return best == null ? pos : best;
    }

    static int countNearFob(ServerLevel level, BlockPos pos, String team, Structure s) {
        if (s == null || s.perFob <= 0) return 0;
        int radius = WarfareConfig.HUB_BUILD_RADIUS.get();
        BlockPos center = fobCenter(level, pos, team, radius);
        double r2 = (double) radius * radius;
        return switch (s) {
                // вражеская станция рядом лимит своей команды не занимает
            case VEHICLE_STATION -> (int) WarfareWorldData.get(level).structures.vehicleStations.stream()
                    .filter(v -> v.pos != null && v.pos.distSqr(center) <= r2)
                    .filter(v -> sameTeamOrNone(v.team, team))
                    .count();
            case HAB -> (int) WarfareWorldData.get(level).structures.habs.stream()
                    .filter(h -> h.pos != null && h.team != null && h.team.equalsIgnoreCase(team))
                    .filter(h -> h.pos.distSqr(center) <= r2)
                    .count();
            case MORTAR -> blocks(level, center, radius, team, ModBlocks.MORTAR_CONSTRUCTION_BE.get())
                    + entities(level, center, radius, team, "mortar");
            case TOW -> blocks(level, center, radius, team, ModBlocks.TOW_CONSTRUCTION_BE.get())
                    + entities(level, center, radius, team, "tow");
            case M2 -> blocks(level, center, radius, team, ModBlocks.M2_CONSTRUCTION_BE.get())
                    + ownEntities(
                            level,
                            center,
                            radius,
                            team,
                            com.pigeostudios.pwp.warfare.entity.ModEntities.M2_BROWNING.get());
            case AGS -> blocks(level, center, radius, team, ModBlocks.AGS_CONSTRUCTION_BE.get())
                    + ownEntities(
                            level, center, radius, team, com.pigeostudios.pwp.warfare.entity.ModEntities.AGS_30.get());
            case FCP_AGS, FCP_ATGM, FCP_MG -> fcpCount(level, center, radius, team, s);
            case DRONE_RELAY -> relayCount(level, center, radius, team);
            default -> 0;
        };
    }

    /** Ретрансляторы связи дронов у ФОБа: каркасы (блок стройки РЭБ со свойством relay) и готовые сущности. */
    private static int relayCount(ServerLevel level, BlockPos center, int radius, String team) {
        int count = 0;
        double r2 = (double) radius * radius;
        ChunkPos min = new ChunkPos(center.offset(-radius, 0, -radius));
        ChunkPos max = new ChunkPos(center.offset(radius, 0, radius));
        for (int cx = min.x; cx <= max.x; cx++) {
            for (int cz = min.z; cz <= max.z; cz++) {
                if (!level.hasChunk(cx, cz)) continue;
                for (var be : level.getChunk(cx, cz).getBlockEntities().values()) {
                    if (be instanceof com.pigeostudios.pwp.warfare.block.RebConstructionBlockEntity frame
                            && com.pigeostudios.pwp.warfare.block.RebConstructionBlock.isRelay(be.getBlockState())
                            && be.getBlockPos().distSqr(center) <= r2
                            && sameTeamOrNone(frame.getTeam(), team)) count++;
                }
            }
        }
        EntityType<?> et = ForgeRegistries.ENTITY_TYPES.getValue(
                new ResourceLocation(com.pigeostudios.pwp.warfare.block.RebConstructionBlock.RELAY_ENTITY));
        if (et != null
                && ForgeRegistries.ENTITY_TYPES.containsKey(
                        new ResourceLocation(com.pigeostudios.pwp.warfare.block.RebConstructionBlock.RELAY_ENTITY)))
            count += ownEntities(level, center, radius, team, et);
        return count;
    }

    /** Установки FCP одного вида у ФОБа: каркасы с флагом {@code fcp} (по блок-сущностям) и готовые сущности FCP. */
    private static int fcpCount(ServerLevel level, BlockPos center, int radius, String team, Structure s) {
        FcpEmplacements.Kind kind = FcpEmplacements.of(s);
        if (kind == null) return 0;
        BlockEntityType<?> type =
                switch (kind) {
                    case AGS -> ModBlocks.AGS_CONSTRUCTION_BE.get();
                    case ATGM -> ModBlocks.TOW_CONSTRUCTION_BE.get();
                    case MG -> ModBlocks.M2_CONSTRUCTION_BE.get();
                };
        int count = 0;
        double r2 = (double) radius * radius;
        ChunkPos min = new ChunkPos(center.offset(-radius, 0, -radius));
        ChunkPos max = new ChunkPos(center.offset(radius, 0, radius));
        for (int cx = min.x; cx <= max.x; cx++) {
            for (int cz = min.z; cz <= max.z; cz++) {
                if (!level.hasChunk(cx, cz)) continue;
                for (var be : level.getChunk(cx, cz).getBlockEntities().values()) {
                    if (be.getType() == type
                            && isFcpFrame(be)
                            && be.getBlockPos().distSqr(center) <= r2
                            && sameTeamOrNone(teamOf(be), team)) count++;
                }
            }
        }
        EntityType<?> et = ForgeRegistries.ENTITY_TYPES.getValue(kind.entityId());
        if (et != null && ForgeRegistries.ENTITY_TYPES.containsKey(kind.entityId()))
            count += ownEntities(level, center, radius, team, et);
        return count;
    }

    /** Каркасы своей команды у ФОБа; каркасы установок FCP (флаг {@code fcp}) — не M2/АГС/ТОУ, их считает {@link #fcpCount}. */
    private static int blocks(ServerLevel level, BlockPos center, int radius, String team, BlockEntityType<?> type) {
        int count = 0;
        double r2 = (double) radius * radius;
        ChunkPos min = new ChunkPos(center.offset(-radius, 0, -radius));
        ChunkPos max = new ChunkPos(center.offset(radius, 0, radius));
        for (int cx = min.x; cx <= max.x; cx++) {
            for (int cz = min.z; cz <= max.z; cz++) {
                if (!level.hasChunk(cx, cz)) continue;
                for (var be : level.getChunk(cx, cz).getBlockEntities().values()) {
                    if (be.getType() == type
                            && !isFcpFrame(be)
                            && be.getBlockPos().distSqr(center) <= r2
                            && sameTeamOrNone(teamOf(be), team)) count++;
                }
            }
        }
        return count;
    }

    private static int entities(ServerLevel level, BlockPos center, int radius, String team, String sbwId) {
        EntityType<?> type = ForgeRegistries.ENTITY_TYPES.getValue(new ResourceLocation("superbwarfare", sbwId));
        if (type == null) return 0;
        return ownEntities(level, center, radius, team, type);
    }

    private static boolean isFcpFrame(net.minecraft.world.level.block.entity.BlockEntity be) {
        return be.getBlockState().hasProperty(FcpEmplacements.FCP)
                && be.getBlockState().getValue(FcpEmplacements.FCP);
    }

    /** Команда каркаса установки; {@code null} — блок-сущность без команды. */
    private static String teamOf(net.minecraft.world.level.block.entity.BlockEntity be) {
        if (be instanceof com.pigeostudios.pwp.warfare.block.M2ConstructionBlockEntity m) return m.getTeam();
        if (be instanceof com.pigeostudios.pwp.warfare.block.AGSConstructionBlockEntity a) return a.getTeam();
        if (be instanceof com.pigeostudios.pwp.warfare.block.TOWConstructionBlockEntity t) return t.getTeam();
        if (be instanceof com.pigeostudios.pwp.warfare.block.MortarConstructionBlockEntity m) return m.getTeam();
        return null;
    }

    /** Без метки команды (или «NEUTRAL») — считается, как у {@link #ownEntities}; чужая — нет. */
    private static boolean sameTeamOrNone(String owner, String team) {
        return owner == null || owner.isEmpty() || owner.equals("NEUTRAL") || owner.equalsIgnoreCase(team);
    }

    /** Установки своей команды у ФОБа: вражеская (поставленная рядом) лимит не занимает; без метки команды — считается. */
    private static int ownEntities(ServerLevel level, BlockPos center, int radius, String team, EntityType<?> type) {
        double r2 = (double) radius * radius;
        AABB box = new AABB(center).inflate(radius);
        return level.getEntities(type, box, e -> {
                    if (e.blockPosition().distSqr(center) > r2) return false;
                    String owner = com.pigeostudios.pwp.warfare.data.state.WarfareData.of(e)
                            .getString(com.pigeostudios.pwp.warfare.data.state.WarfareKeys.VEHICLE_TEAM);
                    return owner == null || owner.isEmpty() || owner.equalsIgnoreCase(team);
                })
                .size();
    }
}
