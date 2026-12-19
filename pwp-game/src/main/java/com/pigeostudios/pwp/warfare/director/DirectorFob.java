package com.pigeostudios.pwp.warfare.director;

import com.pigeostudios.pwp.warfare.block.AGSConstructionBlockEntity;
import com.pigeostudios.pwp.warfare.block.BarbedWireBlockEntity;
import com.pigeostudios.pwp.warfare.block.HubBlockEntity;
import com.pigeostudios.pwp.warfare.block.M2ConstructionBlockEntity;
import com.pigeostudios.pwp.warfare.block.ModBlocks;
import com.pigeostudios.pwp.warfare.block.MortarConstructionBlockEntity;
import com.pigeostudios.pwp.warfare.block.RallyPointBlockEntity;
import com.pigeostudios.pwp.warfare.block.RebConstructionBlockEntity;
import com.pigeostudios.pwp.warfare.block.TOWConstructionBlockEntity;
import com.pigeostudios.pwp.warfare.block.VehicleStationBlockEntity;
import com.pigeostudios.pwp.warfare.block.WallBlockEntity;
import com.pigeostudios.pwp.warfare.data.state.WarfareData;
import com.pigeostudios.pwp.warfare.data.state.WarfareKeys;
import com.pigeostudios.pwp.warfare.match.SmallModeRules;
import com.pigeostudios.pwp.warfare.network.PacketHandler;
import com.pigeostudios.pwp.warfare.util.Teams;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.api.time.GameClock;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Постройки для съёмки «Режиссёра» без лопаты: ФОБ (рация) и ралли в точке под прицелом и «достроить постройку под
 * прицелом». Ставятся настоящие постройки тем же путём, что у радио ({@code PacketRadioAction}): блок, команда,
 * запись в реестре {@code structures}; проверки матча (лимит ФОБов, мейн, грузовик, бойцы рядом) не действуют — это
 * съёмка. Достройка доводит ход стройки до конца тем же счётчиком, что лопата в креативе
 * ({@code addCreativeProgress}): постройка сама становится целой на ближайшем тике (дым, очки, синхронизация).
 */
final class DirectorFob {
    /** Дальность прицела режиссёра (блоков). */
    private static final double RANGE = 96;
    /** Больше любого полного хода стройки — каждая постройка сама обрежет до своего максимума. */
    private static final int FULL = 1_000_000;
    /** Срок ралли — как у поставленного радио (10 минут). */
    private static final long RALLY_TICKS = 12000L;

    private DirectorFob() {}

    /**
     * {@code fob}/{@code rally} — своей команды режиссёра, {@code fobb}/{@code fobr}, {@code rallyb}/{@code rallyr} —
     * синих/красных; {@code finish} — достроить под прицелом.
     */
    static String run(ServerPlayer admin, String action) {
        return switch (action) {
            case "fob" -> fob(admin, team(admin));
            case "fobb" -> fob(admin, "BLUE");
            case "fobr" -> fob(admin, "RED");
            case "rally" -> rally(admin, team(admin));
            case "rallyb" -> rally(admin, "BLUE");
            case "rallyr" -> rally(admin, "RED");
            default -> finish(admin);
        };
    }

    private static String team(ServerPlayer admin) {
        String t = Teams.of(admin);
        return t.equalsIgnoreCase("RED") ? "RED" : "BLUE";
    }

    /** Блок под прицелом; null — мимо. */
    private static BlockHitResult aim(ServerPlayer admin) {
        Vec3 eye = admin.getEyePosition();
        BlockHitResult hit = admin.level()
                .clip(new ClipContext(
                        eye,
                        eye.add(admin.getLookAngle().scale(RANGE)),
                        ClipContext.Block.COLLIDER,
                        ClipContext.Fluid.NONE,
                        admin));
        return hit.getType() == HitResult.Type.MISS ? null : hit;
    }

    /** Свободная клетка над блоком под прицелом (на стене — перед ней). */
    private static BlockPos place(ServerLevel level, BlockHitResult hit) {
        BlockPos pos = hit.getBlockPos().relative(hit.getDirection());
        for (int i = 0; i < 4 && !level.getBlockState(pos).canBeReplaced(); i++) pos = pos.above();
        return level.getBlockState(pos).canBeReplaced() ? pos : null;
    }

    private static String fob(ServerPlayer admin, String team) {
        BlockHitResult hit = aim(admin);
        if (hit == null) return DirectorService.ERR_NO_TARGET;
        ServerLevel level = admin.serverLevel();
        BlockPos pos = place(level, hit);
        if (pos == null) return DirectorService.ERR_NO_TARGET;
        WarfareWorldData data = WarfareWorldData.get(level);
        level.setBlock(pos, ModBlocks.HUB_BLOCK.get().defaultBlockState(), 3);
        if (!(level.getBlockEntity(pos) instanceof HubBlockEntity hub)) return DirectorService.ERR_NO_TARGET;
        hub.setTeam(team);
        WarfareWorldData.HubInfo info = new WarfareWorldData.HubInfo(
                pos, team, false, level.dimension().location().toString());
        info.owner = admin.getStringUUID();
        data.structures.hubs.add(info);
        // запас — как у нового ФОБа радио (без логистики у команды — сразу грузовик)
        int start = SmallModeRules.fobStartSupply(data.vehicles.teamHasLogistics(team));
        if (start > 0) {
            hub.addMaterials(start);
            hub.addAmmo(start);
        }
        hub.addCreativeProgress(FULL);
        hub.setChanged();
        level.sendBlockUpdated(pos, level.getBlockState(pos), level.getBlockState(pos), 3);
        data.setDirty();
        PacketHandler.sendToAllClients(level, data);
        return null;
    }

    private static String rally(ServerPlayer admin, String team) {
        BlockHitResult hit = aim(admin);
        if (hit == null) return DirectorService.ERR_NO_TARGET;
        ServerLevel level = admin.serverLevel();
        BlockPos pos = place(level, hit);
        if (pos == null) return DirectorService.ERR_NO_TARGET;
        WarfareWorldData data = WarfareWorldData.get(level);
        WarfareWorldData.Squad squad = squad(admin, data, team);
        // ралли без отряда снимается само (RallyPointBlockEntity.checkExpiry) — нужен отряд этой команды
        if (squad == null) return "pwpwarfare.bots.error.no_squad";
        if (squad.rallyPos != null && level.isLoaded(squad.rallyPos)) {
            if (level.getBlockEntity(squad.rallyPos) instanceof RallyPointBlockEntity old) old.isDecay = true;
            level.removeBlock(squad.rallyPos, false);
        }
        BlockState state = team.equals("BLUE")
                ? ModBlocks.BLUE_RALLY_BLOCK.get().defaultBlockState()
                : ModBlocks.RED_RALLY_BLOCK.get().defaultBlockState();
        level.setBlock(pos, state, 3);
        squad.rallyPos = pos;
        squad.rallyOwner = admin.getStringUUID();
        squad.rallyDimension = level.dimension().location().toString();
        squad.rallyExpiryTick = GameClock.worldTicks(level) + RALLY_TICKS;
        if (level.getBlockEntity(pos) instanceof RallyPointBlockEntity rbe) {
            rbe.setSquadId(squad.id);
            rbe.setExpiryTick(squad.rallyExpiryTick);
        }
        if (team.equals("BLUE")) data.structures.blueRallies.add(pos);
        else data.structures.redRallies.add(pos);
        data.setDirty();
        PacketHandler.sendToAllClients(level, data);
        PacketHandler.syncSquadsAll(data.squadRegistry.squads);
        return null;
    }

    /** Свой отряд режиссёра, если он в этой команде, иначе первый отряд команды. */
    private static WarfareWorldData.Squad squad(ServerPlayer admin, WarfareWorldData data, String team) {
        int own = WarfareData.of(admin).getInt(WarfareKeys.SQUAD_ID);
        WarfareWorldData.Squad first = null;
        for (WarfareWorldData.Squad s : data.squadRegistry.squads) {
            if (s.team == null || !s.team.equalsIgnoreCase(team)) continue;
            if (s.id == own) return s;
            if (first == null) first = s;
        }
        return first;
    }

    /** Постройка под прицелом (или вплотную к точке попадания) — достроить. */
    private static String finish(ServerPlayer admin) {
        BlockHitResult hit = aim(admin);
        if (hit == null) return DirectorService.ERR_NO_TARGET;
        ServerLevel level = admin.serverLevel();
        BlockPos at = hit.getBlockPos();
        for (BlockPos pos : BlockPos.withinManhattan(at, 1, 1, 1)) {
            if (complete(level.getBlockEntity(pos))) return null;
        }
        return DirectorService.ERR_NO_TARGET;
    }

    private static boolean complete(BlockEntity be) {
        if (be instanceof HubBlockEntity b) b.addCreativeProgress(FULL);
        else if (be instanceof VehicleStationBlockEntity b) b.addCreativeProgress(FULL);
        else if (be instanceof WallBlockEntity b) b.addCreativeProgress(FULL);
        else if (be instanceof BarbedWireBlockEntity b) b.addCreativeProgress(FULL);
        else if (be instanceof AGSConstructionBlockEntity b) b.addCreativeProgress(FULL);
        else if (be instanceof M2ConstructionBlockEntity b) b.addCreativeProgress(FULL);
        else if (be instanceof MortarConstructionBlockEntity b) b.addCreativeProgress(FULL);
        else if (be instanceof TOWConstructionBlockEntity b) b.addCreativeProgress(FULL);
        else if (be instanceof RebConstructionBlockEntity b) b.addCreativeProgress(FULL);
        else return false;
        return true;
    }
}
