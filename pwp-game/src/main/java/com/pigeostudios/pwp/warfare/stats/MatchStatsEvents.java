package com.pigeostudios.pwp.warfare.stats;

import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.api.time.GameClock;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber.Bus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Тик статистики матча: время на ролях и пачка «+XP · Лечение» ({@link MatchStatsTracker#tick}), страховка
 * «бой идёт, а статистика не ведётся» и матч-часть воронки новичка ({@link MatchFunnel}).
 */
@EventBusSubscriber(modid = "pwpwarfare", bus = Bus.FORGE)
public final class MatchStatsEvents {
    private static final Logger LOG = LoggerFactory.getLogger(MatchStatsEvents.class);

    private MatchStatsEvents() {}

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        MatchStatsTracker t = MatchStatsTracker.get();
        if (GameClock.serverTicks(e.getServer()) % 20 == 0) {
            resumeIfFighting(e.getServer(), t);
            MatchFunnel.tick(e.getServer()); // воронка новичка (этап 7): команда, отряд, кит, деплой
        }
        t.tick(e.getServer());
    }

    /**
     * Подвоз людей (очко TRANSPORT водителю): посадка в технику PWP запоминает точку, высадка далеко от неё — очко
     * водителю (первый пассажир машины, не сам высаживающийся). Отменённые посадки сюда не приходят.
     */
    @SubscribeEvent(priority = net.minecraftforge.eventbus.api.EventPriority.LOWEST)
    public static void onMount(net.minecraftforge.event.entity.EntityMountEvent e) {
        if (e.getLevel().isClientSide()) return;
        if (!(e.getEntityMounting() instanceof net.minecraft.server.level.ServerPlayer p)) return;
        net.minecraft.world.entity.Entity vehicle = e.getEntityBeingMounted();
        if (vehicle == null
                || !com.pigeostudios.pwp.warfare.data.state.WarfareData.of(vehicle)
                        .contains(com.pigeostudios.pwp.warfare.data.state.WarfareKeys.VEHICLE_TEAM)) return;
        MatchStatsTracker t = MatchStatsTracker.get();
        if (e.isMounting()) {
            t.recordBoard(p);
        } else if (e.isDismounting()) {
            net.minecraft.server.level.ServerPlayer driver =
                    vehicle.getFirstPassenger() instanceof net.minecraft.server.level.ServerPlayer d && d != p
                            ? d
                            : null;
            t.recordExit(p, driver);
        }
    }

    /** Матч-сервер: карта и режим в «Баг или идея» (этап 7); на лобби — «lobby». */
    @SubscribeEvent
    public static void onServerStarted(net.minecraftforge.event.server.ServerStartedEvent e) {
        if (com.pwp.api.ServerRole.isMatchServer()) MatchFunnel.installFeedbackContext();
    }

    /**
     * Трекер включается только на GO отсчёта ({@code GameLogicEvents}), а «бой идёт» ({@code isGameStarted})
     * хранится в мире. Сервер матча, поднятый на мире с уже идущим боем (перезапуск посреди матча, шаблон, сохранённый
     * в бою), раньше играл весь матч без статистики: смерти 0, итог не уходил в core, наград на экране победы не было.
     * Теперь такой бой подхватывается. Один раз за процесс: после итогов матча (сервер уходит в лобби) — нет.
     */
    private static void resumeIfFighting(net.minecraft.server.MinecraftServer server, MatchStatsTracker t) {
        if (t.isActive() || MatchStatsTracker.finalizedOnce() || server.overworld() == null) return;
        if (com.pigeostudios.pwp.warfare.server.MatchShutdown.returningToLobby()) return;
        WarfareWorldData data = WarfareWorldData.get(server.overworld());
        if (!data.match.isGameStarted) return;
        LOG.warn("Бой идёт, а статистика матча не велась (мир с идущим боем) — статистика подхвачена с этого момента");
        t.startMatch(data.match.currentMapImage, data.match.gameMode != null ? data.match.gameMode : "AAS");
    }
}
