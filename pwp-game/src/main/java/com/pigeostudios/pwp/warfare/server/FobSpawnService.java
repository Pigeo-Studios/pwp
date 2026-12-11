package com.pigeostudios.pwp.warfare.server;

import com.pigeostudios.pwp.warfare.block.HabBlockEntity;
import com.pigeostudios.pwp.warfare.block.HubBlockEntity;
import com.pigeostudios.pwp.warfare.build.FobSpawn;
import com.pigeostudios.pwp.warfare.config.WarfareConfig;
import com.pigeostudios.pwp.warfare.events.GameLogicEvents;
import com.pigeostudios.pwp.warfare.item.EntrenchingToolItem;
import com.pigeostudios.pwp.warfare.network.PacketHandler;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.api.match.GameModes;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Спавн на ФОБе (как в Squad) на сервере: состояние рации, спавн-бункера (HAB) и врагов рядом → {@link FobSpawn}. Одна
 * точка для тика матча ({@code GameLogicEvents.validateAndSync}, раз в секунду), рации ({@code HubBlockEntity}) и
 * запроса деплоя ({@code PacketRespawnRequest}): раньше каждое место считало «враги рядом» само.
 *
 * <p>Бункер ФОБа — ближайший свой {@code HabBlockEntity} в радиусе стройки ({@code hubBuildRadius}) от рации.
 */
public final class FobSpawnService {
    private FobSpawnService() {}

    /** Нужен ли ФОБам команды бункер в этом матче: малый режим, «Стрельбище», нет логистики — нет. */
    public static boolean habNeeded(WarfareWorldData data, String team) {
        String mode = data.match.gameMode;
        return FobSpawn.needsHab(
                GameModes.isSmall(mode),
                GameModes.isTraining(mode),
                team != null && data.vehicles.teamHasLogistics(team));
    }

    /** Ближайший свой бункер у рации {@code radio} (null — нет); пишет позицию в реестре, блок не трогает. */
    public static WarfareWorldData.VehicleStationInfo habOf(
            WarfareWorldData data, BlockPos radio, String team, String dimension) {
        double r2 = Math.pow(WarfareConfig.HUB_BUILD_RADIUS.get(), 2);
        WarfareWorldData.VehicleStationInfo best = null;
        double bestD = r2;
        for (WarfareWorldData.VehicleStationInfo h : data.structures.habs) {
            if (h.team == null || !h.team.equalsIgnoreCase(team)) continue;
            if (dimension != null && h.dimension != null && !h.dimension.equals(dimension)) continue;
            double d = h.pos.distSqr(radio);
            if (d <= bestD) {
                bestD = d;
                best = h;
            }
        }
        return best;
    }

    /**
     * Причина «спавна нет» у ФОБа {@code hub} (null — можно); заодно обновляет в {@code hub} сведения о бункере
     * ({@code habPos}, {@code habBuilt}, {@code habNeeded}) для клиента.
     */
    public static FobSpawn.Reason evaluate(ServerLevel level, WarfareWorldData data, WarfareWorldData.HubInfo hub) {
        boolean needed = habNeeded(data, hub.team);
        WarfareWorldData.VehicleStationInfo hab = habOf(data, hub.pos, hub.team, hub.dimension);
        boolean habBuilt = hab != null
                && level.isLoaded(hab.pos)
                && level.getBlockEntity(hab.pos) instanceof HabBlockEntity
                && EntrenchingToolItem.isOperational(level.getBlockState(hab.pos));
        hub.habNeeded = needed;
        hub.habPos = hab == null ? null : hab.pos;
        hub.habBuilt = habBuilt;

        boolean radioOk = true;
        boolean burning = false;
        if (level.isLoaded(hub.pos) && level.getBlockEntity(hub.pos) instanceof HubBlockEntity radio) {
            radioOk = radio.spawnAllowed();
            burning = radio.isBurning();
        }
        boolean enemies;
        if (needed && hab != null) {
            enemies = FobSpawn.habOverrun(enemyDistances(level, hab.pos, hub.team, FobSpawn.MAX_RADIUS));
        } else {
            enemies = FobSpawn.radioOverrun(
                    GameLogicEvents.getEnemyCount(level, hub.pos, hub.team, WarfareConfig.HUB_BLOCK_RADIUS.get()),
                    WarfareConfig.HUB_BLOCK_ENEMY_COUNT.get());
        }
        return FobSpawn.denyReason(new FobSpawn.State(radioOk, burning, needed, hab != null, habBuilt, enemies));
    }

    /**
     * Сверить спавн у ФОБа и записать в {@code hub} ({@code isBlocked}, {@code spawnReason}, бункер); true — что-то
     * поменялось (пора слать SyncGameData). Бункер вышел из строя / заработал — строка своей команде.
     */
    public static boolean refresh(ServerLevel level, WarfareWorldData data, WarfareWorldData.HubInfo hub) {
        BlockPos oldHab = hub.habPos;
        boolean oldBuilt = hub.habBuilt;
        boolean oldNeeded = hub.habNeeded;
        int oldReason = hub.spawnReason;
        FobSpawn.Reason reason = evaluate(level, data, hub);
        int code = FobSpawn.code(reason);
        boolean blocked = reason != null;
        boolean changed = hub.isBlocked != blocked
                || oldReason != code
                || oldBuilt != hub.habBuilt
                || oldNeeded != hub.habNeeded
                || !java.util.Objects.equals(oldHab, hub.habPos);
        if (hub.spawnChecked && hub.habNeeded && oldReason != code) announce(level, hub, oldReason, code);
        hub.isBlocked = blocked;
        hub.spawnReason = code;
        hub.spawnChecked = true;
        return changed;
    }

    /** Сверить ФОБ у рации {@code radio} и разослать, если поменялось (зовёт рация при смене своего состояния). */
    public static void refreshAt(ServerLevel level, BlockPos radio) {
        WarfareWorldData data = WarfareWorldData.get(level);
        for (WarfareWorldData.HubInfo h : data.structures.hubs) {
            if (!h.pos.equals(radio)) continue;
            if (refresh(level, data, h)) {
                data.setDirty();
                PacketHandler.sendToAllClients(level, data);
            }
            return;
        }
    }

    /** Где искать точку появления: у бункера, если ФОБу он нужен и стоит, иначе у рации. */
    public static BlockPos spawnCenter(WarfareWorldData.HubInfo hub) {
        return hub.habNeeded && hub.habPos != null ? hub.habPos : hub.pos;
    }

    /** Строка команде: бункер вышел из строя или снова принимает (рация и враги — своими строками/без строки). */
    private static void announce(ServerLevel level, WarfareWorldData.HubInfo hub, int oldCode, int newCode) {
        FobSpawn.Reason was = FobSpawn.Reason.byCode(oldCode);
        FobSpawn.Reason now = FobSpawn.Reason.byCode(newCode);
        boolean habWas = was == FobSpawn.Reason.NO_HAB || was == FobSpawn.Reason.HAB_DOWN;
        boolean habNow = now == FobSpawn.Reason.NO_HAB || now == FobSpawn.Reason.HAB_DOWN;
        String key = null;
        ChatFormatting color = ChatFormatting.GREEN;
        if (habWas && now == null) {
            key = "pwpwarfare.msg.fob.hab_online";
        } else if (habNow && !habWas && was != FobSpawn.Reason.RADIO_BURNING && was != FobSpawn.Reason.RADIO_DAMAGED) {
            key = "pwpwarfare.msg.fob.hab_offline";
            color = ChatFormatting.YELLOW;
        }
        if (key == null) return;
        PacketHandler.tellTeam(
                level.getServer(),
                hub.team,
                Component.translatable(key, hub.pos.getX(), hub.pos.getZ()).withStyle(color));
    }

    /** Расстояния до живых врагов (не наблюдатели, не в ноке) в радиусе {@code radius} от точки. */
    static double[] enemyDistances(ServerLevel level, BlockPos pos, String allyTeam, double radius) {
        Vec3 c = Vec3.atCenterOf(pos);
        List<ServerPlayer> near = level.getEntitiesOfClass(ServerPlayer.class, new AABB(pos).inflate(radius));
        return near.stream()
                .filter(p -> !p.isSpectator()
                        && p.isAlive()
                        && p.getTeam() != null
                        && !p.getTeam().getName().equalsIgnoreCase(allyTeam)
                        && !com.pigeostudios.pwp.warfare.util.Downed.is(p))
                .mapToDouble(p -> p.position().distanceTo(c))
                .toArray();
    }
}
