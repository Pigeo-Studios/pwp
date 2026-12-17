package com.pigeostudios.pwp.warfare.server;

import com.pigeostudios.pwp.warfare.config.WarfareConfig;
import com.pigeostudios.pwp.warfare.stats.MatchStatsTracker;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.api.bot.Bots;
import com.pwp.api.lobby.MatchStopTiming;
import com.pwp.api.time.GameClock;
import com.pwp.api.util.PlayerFeedback;
import com.pwp.coreclient.network.ConnectToServerPacket;
import com.pwp.coreserver.TransferHosts;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.server.ServerLifecycleHooks;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Выключение матч-сервера после матча — ЕДИНСТВЕННЫЙ путь возврата в лобби: по таймеру (экран итогов
 * {@code MatchStatsTracker.END_SCREEN_SECONDS}) начинается возврат, и сигнал остановки от лобби ({@code stop.signal},
 * проверка раз в секунду). Раньше победа запускала два таймера: этот и поток {@code PWPMatchShutdown} из
 * {@code MatchStatsTracker.scheduleServerShutdown} ({@code finalizeMatch} вызывался до {@link #schedule}, и проверка
 * «уже запланировано» не срабатывала). Теперь {@code scheduleServerShutdown} лишь ставит этот таймер. Тикает на
 * главном потоке и в паузе матча.
 *
 * <p>Возврат — по правилу {@link LobbyReturn} (pwp-logic): перед перебросом матч в фоне проверяет, отвечает ли лобби
 * (порт {@code lobbyPort}: loopback и адреса переброса игроков); молчит — игроки остаются на матче, видят «лобби
 * недоступно — повтор через N с», проверка повторяется; кто после переброса всё ещё здесь — получает его ещё раз.
 * Сервер останавливается, когда людей не осталось; по пределу ожидания оставшихся кикает с причиной. Раньше переброс
 * шёл вслепую, а halt через 2 с выкидывал всех, кто не ушёл.
 */
public final class MatchShutdown {
    private static final Logger LOGGER = LoggerFactory.getLogger(MatchShutdown.class);
    /** Клиентам на переход в лобби до следующей проверки (обычно — до halt). */
    static final int HALT_AFTER_TRANSFER_TICKS = MatchStopTiming.HALT_AFTER_TRANSFER_TICKS;
    /** Кикнутым — дойти пакету с причиной до halt, тиков. */
    private static final int HALT_AFTER_KICK_TICKS = 20;

    /** Проверка лобби — сокеты с таймаутом, только в фоне (главный поток не ждёт сеть). */
    private static final ExecutorService PROBE_POOL = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "PWP-LobbyProbe");
        t.setDaemon(true);
        return t;
    });

    private static int timer = -1;
    private static MinecraftServer target = null;

    // возврат идёт (после таймера): тики начала, следующей проверки, сколько раз слали переброс
    private static boolean returning = false;
    private static long returnStart;
    private static long nextCheck;
    /** Раз слали переброс (для журнала и болванчиков). */
    private static int rounds;
    /** Перебросы каждого человека: вошедший посреди возврата получает свои, а не кик по общему счёту. */
    private static final Map<UUID, Integer> TRANSFERS = new HashMap<>();
    /** Последняя проверка лобби прошла — причина кика «переброс не увёл», а не «лобби недоступно». */
    private static boolean lastProbeOk;
    /** Последний шаг — «ждать лобби»: раз в секунду экшенбар с отсчётом. */
    private static boolean waiting;
    /** Строка в чат «лобби недоступно, ждём до N с» — один раз за возврат. */
    private static boolean warned;
    /** Оставшихся уже кикнули — на следующей проверке halt. */
    private static boolean kicked;

    private static CompletableFuture<Probe> probe;
    /** Лобби само прислало {@code stop.signal} — оно живо, переброс без проверки (как раньше). */
    private static boolean lobbySignalled;

    /** Итог проверки лобби: ответило ли и что не так с адресами (для журнала). */
    private record Probe(boolean reachable, String failures) {}

    private MatchShutdown() {}

    /**
     * Через {@code ticks} тиков начать возврат всех в лобби (сервер остановится, когда людей не останется).
     * Уже запланировано — срок не продлевается (повторный вызов с итогов матча ничего не меняет).
     */
    public static void schedule(MinecraftServer server, int ticks) {
        if (returningToLobby()) return;
        timer = Math.max(1, ticks);
        target = server;
    }

    public static boolean returningToLobby() {
        return timer > 0 || returning;
    }

    /** Каждый тик сервера (END), из {@code GameLogicEvents.onServerTick}. */
    public static void tick(MinecraftServer server) {
        if (timer > 0) {
            timer--;
            if (timer == 0 && target != null) {
                returning = true;
                returnStart = GameClock.serverTicks(target);
                nextCheck = returnStart;
                rounds = 0;
                TRANSFERS.clear();
                lastProbeOk = false;
                waiting = false;
                warned = false;
                kicked = false;
                probe = null;
            }
        }
        if (returning && target != null) tickReturn(target);

        // Check for admin stop signal from lobby
        // файл проверяется раз в секунду (раньше — Files.exists каждый тик главного потока)
        Path stopSignal = Path.of("stop.signal");
        if (GameClock.serverTicks(server) % MatchStopTiming.SIGNAL_POLL_TICKS == 0 && Files.exists(stopSignal)) {
            LOGGER.info("Stop signal received, shutting down gracefully");
            // сигнал пишет живое лобби — переброс без проверки (иначе ложный «лобби молчит» держал бы людей до кика)
            lobbySignalled = true;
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

    /** Шаг возврата по {@link LobbyReturn}: проверка лобби в фоне, переброс, ожидание с отсчётом, кик, halt. */
    private static void tickReturn(MinecraftServer server) {
        long now = GameClock.serverTicks(server);
        long elapsed = now - returnStart;
        if (probe != null) {
            if (!probe.isDone()) return;
            Probe result = probe.isCompletedExceptionally() ? new Probe(false, "проверка упала") : probe.join();
            probe = null;
            lastProbeOk = result.reachable();
            LobbyReturn.Step step = LobbyReturn.afterProbe(result.reachable());
            if (step == LobbyReturn.Step.TRANSFER) {
                waiting = false;
                transferAll(server);
            } else {
                waiting = true;
                LOGGER.warn(
                        "Возврат в лобби: лобби не отвечает ({}), повтор; до кика {} с",
                        result.failures(),
                        LobbyReturn.secondsUntilGiveUp(elapsed));
                if (!warned) {
                    warned = true;
                    for (ServerPlayer p : people(server)) {
                        p.sendSystemMessage(
                                Component.translatable(
                                                "pwpwarfare.match.lobby_unavailable",
                                                LobbyReturn.secondsUntilGiveUp(elapsed))
                                        .withStyle(ChatFormatting.YELLOW),
                                false);
                    }
                }
            }
            nextCheck = now + LobbyReturn.nextCheckTicks(step, elapsed, HALT_AFTER_TRANSFER_TICKS);
            if (waiting) remindWaiting(server, now);
            return;
        }
        if (now < nextCheck) {
            // отсчёт до повтора — раз в секунду, экшенбаром (плашка над хотбаром)
            if (waiting && (nextCheck - now) % LobbyReturn.TICKS_PER_SECOND == 0) remindWaiting(server, now);
            return;
        }
        List<ServerPlayer> people = people(server);
        if (kicked) {
            halt(server, "Возврат в лобби: лобби так и не ответило, оставшиеся кикнуты, сервер останавливается");
            return;
        }
        switch (LobbyReturn.beforeProbe(people.size(), elapsed, fewestTransfers(people))) {
            case HALT -> halt(server, "Возврат в лобби: игроки перенесены, сервер останавливается");
            case KICK -> {
                String key = LobbyReturn.kickKey(lastProbeOk);
                LOGGER.warn(
                        "Возврат в лобби: {} чел. не ушли (переброс {} раз, ждали {} с) — кик с причиной {}",
                        people.size(),
                        rounds,
                        LobbyReturn.secondsCeil(elapsed),
                        key);
                // по копии списка: disconnect на серверном потоке убирает игрока сразу
                for (ServerPlayer p : people) {
                    p.connection.disconnect(Component.translatable(key));
                }
                kicked = true;
                waiting = false;
                nextCheck = now + HALT_AFTER_KICK_TICKS;
            }
            default -> {
                // у кого свои перебросы кончились — кик (переброс слали только после ответа лобби); остальным —
                // проверка
                List<ServerPlayer> left = kickExhausted(people);
                probe = lobbySignalled
                        ? CompletableFuture.completedFuture(new Probe(true, ""))
                        : probeLobby(lobbyHosts(left), WarfareConfig.LOBBY_PORT.get());
            }
        }
    }

    /** Наименьшее число перебросов среди людей на матче (не получавшему ещё ни одного — 0). */
    private static int fewestTransfers(List<ServerPlayer> people) {
        int fewest = Integer.MAX_VALUE;
        for (ServerPlayer p : people) fewest = Math.min(fewest, TRANSFERS.getOrDefault(p.getUUID(), 0));
        return fewest == Integer.MAX_VALUE ? 0 : fewest;
    }

    /** Кикнуть тех, чьи перебросы кончились (лобби отвечало, а они всё ещё здесь); вернуть остальных. */
    private static List<ServerPlayer> kickExhausted(List<ServerPlayer> people) {
        List<ServerPlayer> left = new ArrayList<>();
        // people — копия: disconnect на серверном потоке убирает игрока сразу
        for (ServerPlayer p : people) {
            if (LobbyReturn.exhausted(TRANSFERS.getOrDefault(p.getUUID(), 0))) {
                LOGGER.warn(
                        "Возврат в лобби: {} не ушёл после {} перебросов — кик",
                        p.getGameProfile().getName(),
                        LobbyReturn.MAX_TRANSFERS);
                p.connection.disconnect(Component.translatable(LobbyReturn.KICK_NOT_MOVED));
            } else {
                left.add(p);
            }
        }
        return left;
    }

    /**
     * Переброс всех в лобби (как раньше: каждому — его адрес по {@link TransferHosts}). Человеку — пока не кончились его
     * {@link LobbyReturn#MAX_TRANSFERS} перебросов; строка «возврат в лобби» — с его первым перебросом.
     */
    private static void transferAll(MinecraftServer server) {
        int lobbyPort = WarfareConfig.LOBBY_PORT.get();
        boolean firstRound = rounds == 0;
        rounds++;
        for (ServerPlayer player : new ArrayList<>(server.getPlayerList().getPlayers())) {
            boolean first = firstRound;
            if (!Bots.isBot(player)) {
                int done = TRANSFERS.getOrDefault(player.getUUID(), 0);
                // свои перебросы кончились — кик на следующей проверке
                if (LobbyReturn.exhausted(done)) continue;
                TRANSFERS.put(player.getUUID(), done + 1);
                first = done == 0;
            }
            // Локальные игроки получают LAN-адрес лобби, внешние — домен
            String lobbyHost = TransferHosts.resolveTransferHost(player);
            if (first) {
                player.sendSystemMessage(
                        Component.translatable("pwpwarfare.match.return_to_lobby")
                                .withStyle(ChatFormatting.YELLOW),
                        false);
            }
            com.pwp.coreclient.network.PacketHandler.INSTANCE.send(
                    net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> player),
                    new ConnectToServerPacket(lobbyHost, lobbyPort));
        }
    }

    /** «Лобби недоступно — повтор через N с» каждому человеку на матче. */
    private static void remindWaiting(MinecraftServer server, long now) {
        int secs = LobbyReturn.secondsCeil(nextCheck - now);
        for (ServerPlayer p : people(server)) PlayerFeedback.info(p, "pwpwarfare.match.lobby_retry", secs);
    }

    /** Люди на матче — без болванчиков (они не уходят сами и не должны держать сервер). */
    private static List<ServerPlayer> people(MinecraftServer server) {
        List<ServerPlayer> out = new ArrayList<>();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) if (!Bots.isBot(p)) out.add(p);
        return out;
    }

    /** Куда стучаться: loopback (лобби на той же машине) и адреса, которые получат сами игроки. */
    private static List<String> lobbyHosts(List<ServerPlayer> people) {
        Set<String> hosts = new LinkedHashSet<>();
        hosts.add(LobbyReturn.LOOPBACK);
        for (ServerPlayer p : people) {
            String h = TransferHosts.resolveTransferHost(p);
            if (h != null && !h.isBlank()) hosts.add(h);
        }
        return List.copyOf(hosts);
    }

    /** Отвечает ли лобби хоть по одному адресу (TCP-подключение к порту), в фоне. */
    private static CompletableFuture<Probe> probeLobby(List<String> hosts, int port) {
        return CompletableFuture.supplyAsync(
                () -> {
                    StringBuilder failures = new StringBuilder();
                    for (String host : hosts) {
                        try (Socket s = new Socket()) {
                            s.connect(new InetSocketAddress(host, port), LobbyReturn.PROBE_TIMEOUT_MS);
                            return new Probe(true, "");
                        } catch (IOException | RuntimeException e) {
                            if (failures.length() > 0) failures.append("; ");
                            failures.append(host)
                                    .append(':')
                                    .append(port)
                                    .append(" — ")
                                    .append(e);
                        }
                    }
                    return new Probe(false, failures.toString());
                },
                PROBE_POOL);
    }

    private static void halt(MinecraftServer server, String why) {
        LOGGER.info(why);
        server.halt(false);
        target = null;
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
