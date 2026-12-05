package com.pigeostudios.pwp.warfare.server;

import com.pigeostudios.pwp.warfare.stats.MatchStatsTracker;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.api.core.CoreApi;
import com.pwp.api.core.Heartbeat;
import com.pwp.api.lobby.MatchServerName;
import com.pwp.coreserver.CoreServerMod;
import java.nio.file.Path;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.loading.FMLEnvironment;
import net.minecraftforge.server.ServerLifecycleHooks;

/**
 * Heartbeat матч-сервера: раз в ~10 секунд сообщает core-service реальный онлайн,
 * тикеты и фазу матча. Лобби опрашивает эти данные и показывает их в GUI.
 */
public class MatchHeartbeatSender {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(MatchHeartbeatSender.class);

    private int ticks = 0;

    public static void register() {
        MinecraftForge.EVENT_BUS.register(new MatchHeartbeatSender());
    }

    @SubscribeEvent
    public void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        if (!FMLEnvironment.dist.isDedicatedServer()) return;
        if (!CoreServerMod.isMatchServer) return;
        if (++ticks < 200) return;
        ticks = 0;

        try {
            MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
            if (server == null) return;
            ServerLevel level = server.overworld();
            if (level == null) return;

            WarfareWorldData data = WarfareWorldData.get(level);
            // с болванчиками, если они занимают слоты: по этому числу лобби ставит людей в очередь
            int online = com.pwp.api.bot.Bots.slotCount(server);
            int port = server.getPort();
            if (port <= 0) port = 25565;

            String dir = Path.of("").toAbsolutePath().getFileName().toString();
            com.pwp.api.match.layer.Layer layer = LayerSkyService.current();
            CoreApi.sendHeartbeat(LobbyHandoff.withPrep(new Heartbeat(MatchServerName.of(dir), online)
                    .port(port)
                    .perf(server.getAverageTickTime())
                    .players(server)
                    .match(
                            data.match.currentMapImage != null ? data.match.currentMapImage : "",
                            data.match.gameMode != null ? data.match.gameMode : "aas",
                            data.match.blueFaction,
                            data.match.redFaction,
                            data.match.blueTickets,
                            data.match.redTickets,
                            data.match.isGameStarted ? "PLAYING" : "STARTING",
                            server.getPlayerList().getMaxPlayers(),
                            MatchStatsTracker.get().getStartedAt(),
                            online)
                    .layer(
                            layer == null ? null : layer.id(),
                            layer == null ? null : layer.time().id(),
                            layer == null ? null : layer.weather().id())));
        } catch (RuntimeException e) {
            // heartbeat не должен ломать тик, но ошибку сборки данных видно в логе
            LOG.warn("Не удалось отправить heartbeat матча", e);
        }
    }
}
