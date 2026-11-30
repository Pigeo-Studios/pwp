package com.pwp.coreserver.metrics;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.pwp.api.core.CoreApi;
import com.pwp.api.progress.Funnel;
import com.pwp.api.time.GameClock;
import com.pwp.api.util.ServerThread;
import java.nio.file.Path;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import net.minecraft.server.MinecraftServer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Воронка новичка (этап 7): события шагов {@link Funnel.Step} пишет СЕРВЕР, клиент ничего не шлёт. Каждый шаг
 * игрока — один раз за сессию лобби ({@link #newSession} при входе в лобби) или за матч (матч = отдельный процесс
 * сервера). События копятся в очереди и уходят в core пачкой раз в {@link #FLUSH_TICKS} тиков без ожидания на
 * главном потоке; core недоступен — пачка теряется (это метрика, не данные игрока), в лог одна строка.
 *
 * <p>Точки записи: лобби — {@code LobbyMod.onPlayerJoin} (LOBBY), голоса карты/режима/сторон (VOTE); матч —
 * {@code MatchFunnel} (команда, отряд, кит, деплой — раз в секунду по состоянию игрока).
 */
@Mod.EventBusSubscriber(modid = "pwpcore", bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class FunnelEvents {
    private static final Logger LOG = LoggerFactory.getLogger(FunnelEvents.class);
    static final int FLUSH_TICKS = 200;
    static final int MAX_BATCH = 500;

    private static final Set<String> SEEN = ConcurrentHashMap.newKeySet();
    private static final ConcurrentLinkedQueue<JsonObject> QUEUE = new ConcurrentLinkedQueue<>();

    private FunnelEvents() {}

    /** Новая сессия игрока (вход в лобби): шаги считаются заново. */
    public static void newSession(UUID uuid) {
        String prefix = uuid + "|";
        SEEN.removeIf(k -> k.startsWith(prefix));
    }

    /** Шаг игрока; повтор в той же сессии/матче — без записи. Без ключа core — ничего. */
    public static void record(UUID uuid, Funnel.Step step) {
        if (uuid == null || step == null || !CoreApi.isConfigured()) return;
        if (com.pwp.api.bot.Bots.isBot(uuid)) return;
        if (!SEEN.add(uuid + "|" + step.id())) return;
        JsonObject e = new JsonObject();
        e.addProperty("uuid", uuid.toString());
        e.addProperty("step", step.id());
        e.addProperty("at", GameClock.realMillis());
        QUEUE.add(e);
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent e) {
        if (e.phase != TickEvent.Phase.END || QUEUE.isEmpty()) return;
        if (GameClock.serverTicks(e.getServer()) % FLUSH_TICKS != 0 && QUEUE.size() < MAX_BATCH) return;
        flush(e.getServer());
    }

    static void flush(MinecraftServer server) {
        JsonArray events = new JsonArray();
        JsonObject next;
        while (events.size() < MAX_BATCH && (next = QUEUE.poll()) != null) events.add(next);
        if (events.isEmpty()) return;
        JsonObject batch = new JsonObject();
        batch.addProperty("server", serverName());
        batch.add("events", events);
        int n = events.size();
        ServerThread.thenOnServer(CoreApi.sendFunnelEvents(batch), server, resp -> {
            if (!CoreApi.isSuccess(resp)) LOG.warn("Воронка: {} событий не записаны в core", n);
        });
    }

    /** Папка сервера (lobby, match_01) — как у жалоб. */
    static String serverName() {
        Path dir = Path.of("").toAbsolutePath().getFileName();
        return dir == null ? "server" : dir.toString();
    }
}
