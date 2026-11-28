package com.pigeostudios.sbwchunkload.watcher;

import com.pigeostudios.sbwchunkload.ticket.ChunkTicketManager;
import net.minecraft.server.MinecraftServer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Watches the server simulation distance and reports the effective ticket
 * level to {@link ChunkTicketManager}. A separate service: neither the tracker
 * nor the ticket manager reads the server config itself.
 *
 * <p>Ticket distance = min(3, simulationDistance), and 3 when the value is 0
 * (unknown). {@code addRegionTicket} stores {@code 33 - distance} as the ticket
 * level, and chunks tick entities at level &lt;= 31, so distance 1 would load a
 * chunk without ticking it. The integrated server reports simulation-distance 0
 * (dedicated-only field), which is why 0 must fall back to the verified value 3
 * instead of being clamped to 1. The first call happens on the first tick
 * (otherwise the first shots would get level -1), then every 100 ticks.</p>
 */
@Mod.EventBusSubscriber(modid = "sbwchunkload", bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class SimulationDistanceWatcher {

    private static final Logger LOGGER = LogManager.getLogger("sbwchunkload");

    private static int ticketLevel = -1;
    private static int lastSimulationDistance = -1;
    private static int counter = 0;

    private SimulationDistanceWatcher() {}

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;

        MinecraftServer server = event.getServer();
        if (ticketLevel >= 0 && ++counter % 100 != 0) return;

        int simDistance = server.getPlayerList().getSimulationDistance();
        // 0 means "not reported" (integrated server), not "no simulation".
        // Level 1 would map to ticket level 32 = loaded but NOT entity-ticking.
        int level = simDistance <= 0 ? 3 : Math.min(3, Math.max(1, simDistance));
        if (level != ticketLevel || simDistance != lastSimulationDistance) {
            lastSimulationDistance = simDistance;
            ticketLevel = level;
            LOGGER.info("[sbwchunkload] ticketLevel={} (simulationDistance={})", ticketLevel, simDistance);
        }
        for (var levelEntry : server.getAllLevels()) {
            ChunkTicketManager.of(levelEntry).setTicketLevel(ticketLevel);
        }
    }
}
