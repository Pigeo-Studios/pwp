package com.pigeostudios.pwp.warfare.server;

import com.pigeostudios.pwp.warfare.config.WarfareConfig;
import com.pigeostudios.pwp.warfare.events.GameLogicEvents;
import com.pigeostudios.pwp.warfare.match.MatchWatchdog;
import com.pigeostudios.pwp.warfare.stats.MatchStatsTracker;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.api.ServerRole;
import com.pwp.api.time.GameClock;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Сторож матч-сервера на главном потоке (раз в секунду): правила — чистый {@link MatchWatchdog}, лимиты —
 * {@code emptyMatchShutdownMinutes}/{@code noShowShutdownMinutes}/{@code matchMaxMinutes} в
 * {@code pwpwarfare-common.toml}. Только на матч-сервере ({@link ServerRole#isMatchServer()}): на лобби матч-цикла нет.
 */
public final class MatchWatchdogTicker {
    private static final Logger LOG = LoggerFactory.getLogger(MatchWatchdogTicker.class);
    private static final long MIN = 60_000L;
    private static MatchWatchdog watchdog;
    /** Ещё несколько минут разминки после того, как набралось на бой (один раз за матч). */
    private static final com.pwp.api.match.WarmupCountdown WARMUP = new com.pwp.api.match.WarmupCountdown();
    /** Сколько матч простоял на паузе (настенные мс): лимит длины боя паузу не считает. */
    private static final com.pigeostudios.pwp.warfare.match.PauseClock PAUSED_MS =
            new com.pigeostudios.pwp.warfare.match.PauseClock();
    /** Начало боя, для которого запомнена база пауз, и сама база (пауза до этого боя ему не прибавляется). */
    private static long pauseBaseFor = Long.MIN_VALUE;

    private static long pauseBase;

    private MatchWatchdogTicker() {}

    public static void tick(MinecraftServer server) {
        if (GameClock.serverTicks(server) % 20 != 0 || !ServerRole.isMatchServer()) return;
        if (watchdog == null) {
            watchdog = new MatchWatchdog(
                    WarfareConfig.EMPTY_MATCH_SHUTDOWN_MINUTES.get() * MIN,
                    WarfareConfig.NO_SHOW_SHUTDOWN_MINUTES.get() * MIN,
                    WarfareConfig.MATCH_MAX_MINUTES.get() * MIN);
        }
        ServerLevel level = server.overworld();
        WarfareWorldData data = WarfareWorldData.get(level);
        long nowMs = GameClock.realMillis();
        PAUSED_MS.tick(nowMs, data.match.isPaused);
        if (!MatchShutdown.returningToLobby()
                && !LobbyHandoff.isAwaitingSettings()
                && com.pwp.api.match.GameModes.isWarmup(data.match.gameMode)
                && tickWarmup(server, data.match.isGameStarted, data.match.isPaused)) {
            return;
        }
        MatchStatsTracker tracker = MatchStatsTracker.get();
        boolean battle = data.match.isGameStarted && tracker.isActive();
        long startedAt = 0;
        if (battle) {
            // лимит матча на паузе не идёт: начало боя сдвигается на простой после него
            long s = tracker.getStartedAt();
            if (s != pauseBaseFor) {
                pauseBaseFor = s;
                pauseBase = PAUSED_MS.pausedTotal();
            }
            startedAt = s + (PAUSED_MS.pausedTotal() - pauseBase);
        }
        MatchWatchdog.Action action = watchdog.step(new MatchWatchdog.Input(
                nowMs,
                com.pwp.api.bot.Bots.realCount(server),
                LobbyHandoff.isAwaitingSettings(),
                MatchShutdown.returningToLobby(),
                battle,
                startedAt));
        switch (action) {
            case NONE -> {}
            case SHUTDOWN_EMPTY, SHUTDOWN_NO_SHOW -> {
                LOG.info("Сторож матча: {} — сервер останавливается, слот лобби освобождается", action);
                MatchShutdown.stopGracefully(server);
            }
            case END_BY_TIME -> {
                boolean blue = MatchWatchdog.blueWinsOnTime(data.match.blueTickets, data.match.redTickets);
                LOG.info(
                        "Сторож матча: лимит времени {} мин, победа {} по тикетам ({}:{})",
                        WarfareConfig.MATCH_MAX_MINUTES.get(),
                        blue ? "BLUE" : "RED",
                        data.match.blueTickets,
                        data.match.redTickets);
                GameLogicEvents.forceVictory(level, data, blue);
            }
        }
    }

    /** Разминка набрала на бой: отсчёт с уведомлениями, в конце — все в лобби. true — матч завершён. */
    private static boolean tickWarmup(MinecraftServer server, boolean battle, boolean paused) {
        int online = com.pwp.api.bot.Bots.slotCount(server);
        var step = WARMUP.step(GameClock.serverTicks(server), battle, online, paused);
        String time = com.pwp.api.match.WarmupCountdown.clock(step.secondsLeft());
        switch (step.event()) {
            case NONE -> {}
            case STARTED -> {
                LOG.info("Разминка: {} игроков — конец через {}", online, time);
                announce(server, "pwpwarfare.match.warmup_countdown", online, time);
                toast("pwpwarfare.notify.warmup_countdown");
            }
            case SHORTENED -> {
                LOG.info("Разминка: уже {} игроков — конец раньше, через {}", online, time);
                announce(server, "pwpwarfare.match.warmup_shortened", online, time);
            }
            case REMINDER -> {
                announce(server, "pwpwarfare.match.warmup_left", time);
                if (step.secondsLeft() > 30) toast("pwpwarfare.notify.warmup_soon");
            }
            case CANCELLED -> {
                LOG.info("Разминка: {} игроков — отсчёт отменён", online);
                announce(server, "pwpwarfare.match.warmup_cancelled", com.pwp.api.match.Seeding.WARMUP_BELOW);
            }
            case FINISHED -> {
                // итог без победителя → все в лобби → голосование за настоящий бой
                LOG.info("Разминка окончена ({} игроков): лобби запустит обычный бой", online);
                announce(server, "pwpwarfare.match.warmup_over");
                toast("pwpwarfare.notify.warmup_over");
                MatchShutdown.stopGracefully(server);
                return true;
            }
        }
        return false;
    }

    private static void announce(MinecraftServer server, String key, Object... args) {
        server.getPlayerList()
                .broadcastSystemMessage(
                        net.minecraft.network.chat.Component.translatable(key, args)
                                .withStyle(net.minecraft.ChatFormatting.GOLD),
                        false);
    }

    private static void toast(String key) {
        com.pigeostudios.pwp.warfare.network.PacketHandler.INSTANCE.send(
                net.minecraftforge.network.PacketDistributor.ALL.noArg(),
                new com.pigeostudios.pwp.warfare.network.PacketNotification(key, (byte) 0));
    }
}
