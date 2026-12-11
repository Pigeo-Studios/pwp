package com.pigeostudios.pwp.warfare.server;

import com.pigeostudios.pwp.warfare.config.WarfareConfig;
import com.pigeostudios.pwp.warfare.stats.MatchStatsTracker;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.api.lobby.MatchStopTiming;
import com.pwp.api.time.GameClock;
import com.pwp.coreclient.network.ConnectToServerPacket;
import com.pwp.coreserver.TransferHosts;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.server.ServerLifecycleHooks;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Выключение матч-сервера после матча — ЕДИНСТВЕННЫЙ таймер возврата в лобби: «перенести всех в лобби, через
 * {@link #HALT_AFTER_TRANSFER_TICKS} — halt» (экран итогов {@code MatchStatsTracker.END_SCREEN_SECONDS}) и сигнал
 * остановки от лобби ({@code stop.signal}, проверка раз в секунду). Раньше победа запускала два таймера: этот и
 * поток {@code PWPMatchShutdown} из {@code MatchStatsTracker.scheduleServerShutdown} ({@code finalizeMatch}
 * вызывался до {@link #schedule}, и проверка «уже запланировано» не срабатывала). Теперь
 * {@code scheduleServerShutdown} лишь ставит этот таймер. Тикает на главном потоке и в паузе матча.
 */
public final class MatchShutdown {
    private static final Logger LOGGER = LoggerFactory.getLogger(MatchShutdown.class);
    /** Клиентам на переход в лобби до halt (раньше поток ждал 2 с, этот таймер — 0). */
    static final int HALT_AFTER_TRANSFER_TICKS = MatchStopTiming.HALT_AFTER_TRANSFER_TICKS;

    private static int timer = -1;
    private static int haltTimer = -1;
    private static MinecraftServer target = null;

    private MatchShutdown() {}

    /**
     * Через {@code ticks} тиков перенести всех в лобби и через {@link #HALT_AFTER_TRANSFER_TICKS} остановить сервер.
     * Уже запланировано — срок не продлевается (повторный вызов с итогов матча ничего не меняет).
     */
    public static void schedule(MinecraftServer server, int ticks) {
        if (returningToLobby()) return;
        timer = Math.max(1, ticks);
        target = server;
    }

    public static boolean returningToLobby() {
        return timer > 0 || haltTimer > 0;
    }

    /** Каждый тик сервера (END), из {@code GameLogicEvents.onServerTick}. */
    public static void tick(MinecraftServer server) {
        if (timer > 0) {
            timer--;
            if (timer == 0 && target != null) {
                int lobbyPort = WarfareConfig.LOBBY_PORT.get();
                for (ServerPlayer player : target.getPlayerList().getPlayers()) {
                    // Локальные игроки получают LAN-адрес лобби, внешние — домен
                    String lobbyHost = TransferHosts.resolveTransferHost(player);
                    player.sendSystemMessage(
                            Component.translatable("pwpwarfare.match.return_to_lobby")
                                    .withStyle(ChatFormatting.YELLOW),
                            false);
                    com.pwp.coreclient.network.PacketHandler.INSTANCE.send(
                            net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> player),
                            new ConnectToServerPacket(lobbyHost, lobbyPort));
                }
                haltTimer = HALT_AFTER_TRANSFER_TICKS;
            }
        } else if (haltTimer > 0) {
            haltTimer--;
            if (haltTimer == 0 && target != null) {
                LOGGER.info("Возврат в лобби: игроки перенесены, сервер останавливается");
                target.halt(false);
                target = null;
            }
        }

        // Check for admin stop signal from lobby
        // файл проверяется раз в секунду (раньше — Files.exists каждый тик главного потока)
        Path stopSignal = Path.of("stop.signal");
        if (GameClock.serverTicks(server) % MatchStopTiming.SIGNAL_POLL_TICKS == 0 && Files.exists(stopSignal)) {
            LOGGER.info("Stop signal received, shutting down gracefully");
            // сигнал снимаем первым: сбой остановки не должен повторять её каждую секунду
            try {
                Files.deleteIfExists(stopSignal);
            } catch (Exception e) {
                LOGGER.warn("Cannot delete stop signal", e);
            }
            try {
                stopGracefully(ServerLifecycleHooks.getCurrentServer());
            } catch (Exception e) {
                LOGGER.warn("Failed to process stop signal, halting via schedule", e);
                schedule(server, 10);
            }
        }
    }

    /**
     * Корректная остановка матч-сервера (сигнал лобби или сторож {@link MatchWatchdogTicker}): идущий матч
     * завершается с итогами по тикетам (статистика уходит в core, дальше обычный возврат в лобби), без матча —
     * через 10 тиков все в лобби и halt.
     */
    public static void stopGracefully(MinecraftServer srv) {
        if (srv == null) return;
        WarfareWorldData matchData = WarfareWorldData.get(srv.overworld());
        MatchStatsTracker tracker = MatchStatsTracker.get();
        // finalizeMatch сам планирует остановку (scheduleServerShutdown), но только при активном трекере:
        // без него (бой из старого мира, трекер не включился) — прямой возврат в лобби, иначе лобби добивало матч
        if (!tracker.isActive()) {
            schedule(srv, 10);
            return;
        }
        String leader = !matchData.match.isGameStarted
                ? "NONE"
                : matchData.match.blueTickets > matchData.match.redTickets
                        ? "BLUE"
                        : (matchData.match.redTickets > matchData.match.blueTickets ? "RED" : "NONE");
        tracker.finalizeMatch(leader, matchData.match.blueTickets, matchData.match.redTickets);
    }
}
