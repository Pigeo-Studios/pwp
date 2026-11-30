package com.pigeostudios.pwp.warfare.server;

import com.pigeostudios.pwp.warfare.match.ArtilleryPlan;
import com.pigeostudios.pwp.warfare.network.PacketHandler;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.api.util.LogOnce;
import java.util.Iterator;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Удар артиллерии командира. Раньше подтверждение лишь добавляло {@code ActiveStrike}: тикера не
 * было — взрывов не было, а зона на карте висела вечно и копилась в сохранениях.
 *
 * <p>Расписание и точки — {@link ArtilleryPlan} (фича 7): подлёт, 3 пристрелочных, 5 с тишины, 3 залпа по 15 с через
 * 10 с; зона — круг или прямоугольник командира (огонь от начала к концу). По истечении удар снимается и состояние
 * рассылается (только своей команде — TeamVisibility).
 * Ландшафт не ломается ({@code ExplosionInteraction.NONE}): урон — игрокам и технике.
 */
@EventBusSubscriber(modid = "pwpwarfare")
public final class ArtilleryTicker {
    private static final Logger LOG = LoggerFactory.getLogger(ArtilleryTicker.class);

    private ArtilleryTicker() {}

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        MinecraftServer server = event.getServer();
        for (ServerLevel level : server.getAllLevels()) {
            WarfareWorldData data = WarfareWorldData.get(level);
            if (data.match.activeStrikes.isEmpty() || data.match.isPaused) continue;
            tick(level, data);
        }
    }

    private static void tick(ServerLevel level, WarfareWorldData data) {
        boolean changed = false;
        Iterator<WarfareWorldData.ActiveStrike> it = data.match.activeStrikes.iterator();
        while (it.hasNext()) {
            WarfareWorldData.ActiveStrike s = it.next();
            if (s.pos == null || s.ticksLeft > ArtilleryPlan.TOTAL_TICKS) {
                s.ticksLeft = Math.min(Math.max(s.ticksLeft, 0), ArtilleryPlan.TOTAL_TICKS);
            }
            ArtilleryPlan.Shot shot =
                    s.pos == null ? null : ArtilleryPlan.shotAt(ArtilleryPlan.TOTAL_TICKS - s.ticksLeft);
            if (shot != null) fireShell(level, data, s, shot);
            s.ticksLeft--;
            if (s.ticksLeft <= 0 || s.pos == null) {
                it.remove();
                changed = true;
            }
        }
        if (changed) {
            data.setDirty();
            PacketHandler.sendToAllClients(level, data);
        }
    }

    private static void fireShell(
            ServerLevel level, WarfareWorldData data, WarfareWorldData.ActiveStrike s, ArtilleryPlan.Shot shot) {
        double[] d = s.zone().point(shot, level.random.nextDouble(), level.random.nextDouble());
        int x = (int) Math.floor(d[0]);
        int z = (int) Math.floor(d[1]);
        BlockPos column = new BlockPos(x, s.pos.getY(), z);
        if (!level.isLoaded(column)) return; // чанк не загружен — снаряд «ушёл в молоко», чанки не грузим
        try {
            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            // настоящий снаряд SBW дугой со стороны своего мейна (прилёт видно и слышно, урон всем)
            var mains = "RED".equalsIgnoreCase(s.team) ? data.match.redSpawns : data.match.blueSpawns;
            BlockPos main = mains == null
                    ? null
                    : mains.get(level.dimension().location().toString());
            StrikeShells.artillery(level, x + 0.5, y, z + 0.5, main, s.owner);
        } catch (RuntimeException e) {
            LogOnce.warn(LOG, "art-shell", "Разрыв снаряда артиллерии не удался", e);
        }
    }
}
