package com.pigeostudios.pwp.warfare.server.map;

import com.google.gson.JsonObject;
import com.pigeostudios.pwp.warfare.map.PregenPlan;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.api.time.GameClock;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Прогрузка всей карты (как подготовка карты в Squad — у всех видна целиком): чанки играбельной зоны, которые мир ещё
 * не генерировал, генерируются один раз и сохраняются, затем {@link MapPrerender} перерисовывает тайлы, и карта у
 * всех игроков приходит из кэша (сервер рендерит тайл один раз, клиенты держат его на диске).
 *
 * <p>Нагрузка: на главном потоке, не дольше {@link #BUDGET_NS} за тик (с игроками — {@link #BUDGET_BUSY_NS});
 * один чанк — неделимая работа, поэтому сам запускается только на пустом сервере, а с игроками — по кнопке админа
 * (вкладка «Матч»). Готово — флаг {@code data/pwp_map_pregen.txt} с подписью зоны (у копий шаблона матча — уже есть).
 */
@Mod.EventBusSubscriber(modid = "pwpwarfare")
public final class MapPregen {
    private static final Logger LOG = LoggerFactory.getLogger(MapPregen.class);

    static final long BUDGET_NS = 20_000_000L;
    static final long BUDGET_BUSY_NS = 4_000_000L;
    /** Как часто проверять, не пора ли прогрузить самому (пустой сервер, зона без флага). */
    static final int AUTO_CHECK_TICKS = 200;

    private static final Deque<int[]> QUEUE = new ArrayDeque<>();
    private static int total, done;
    private static String zoneSig;
    private static long startedMs;
    private static int tick;
    /** Запущено админом — идёт и с игроками (медленнее); сам запущенный — только на пустом сервере. */
    private static boolean manual;

    private MapPregen() {}

    /** Запустить (или перезапустить) прогрузку зоны; null — запущено, иначе ключ lang причины. */
    public static String start(ServerLevel level) {
        String err = begin(level);
        if (err == null) manual = true;
        return err;
    }

    private static String begin(ServerLevel level) {
        double[] b = MapTileService.zoneBounds(level);
        if (b == null) return "pwpwarfare.admin.map_pregen.no_zone";
        var match = WarfareWorldData.get(level).match;
        var chunks = PregenPlan.chunks(b[0], b[1], b[2], b[3], match.mapCenterX, match.mapCenterZ);
        if (chunks.isEmpty()) return "pwpwarfare.admin.map_pregen.too_big";
        QUEUE.clear();
        QUEUE.addAll(chunks);
        total = chunks.size();
        done = 0;
        zoneSig = PregenPlan.signature(b[0], b[1], b[2], b[3]);
        startedMs = GameClock.realMillis();
        LOG.info("Прогрузка карты: {} чанков зоны {}", total, zoneSig);
        return null;
    }

    public static boolean running() {
        return !QUEUE.isEmpty();
    }

    /** Состояние для админки: running, percent, done, total, ready (зона уже прогружена). */
    public static JsonObject status(ServerLevel level) {
        JsonObject o = new JsonObject();
        o.addProperty("running", running());
        o.addProperty("percent", PregenPlan.percent(done, total));
        o.addProperty("done", done);
        o.addProperty("total", total);
        double[] b = MapTileService.zoneBounds(level);
        o.addProperty(
                "ready",
                b != null && PregenPlan.signature(b[0], b[1], b[2], b[3]).equals(readFlag(level)));
        return o;
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        MinecraftServer server = event.getServer();
        ServerLevel level = server == null ? null : server.overworld();
        if (level == null) return;
        boolean empty = server.getPlayerList().getPlayerCount() == 0;
        if (QUEUE.isEmpty()) {
            // лобби (мир — стрельбище, LobbyRangeService) карту матча не прогружает: 16 тыс. чанков впустую
            if (empty
                    && !com.pigeostudios.pwp.warfare.server.LobbyRangeService.active()
                    && ++tick >= AUTO_CHECK_TICKS) {
                tick = 0;
                double[] b = MapTileService.zoneBounds(level);
                if (b != null && !PregenPlan.signature(b[0], b[1], b[2], b[3]).equals(readFlag(level))) {
                    manual = false;
                    begin(level);
                }
            }
            return;
        }
        if (!empty && !manual) return; // сам запущенный — пауза, пока на сервере игроки (матч важнее)
        long budget = empty ? BUDGET_NS : BUDGET_BUSY_NS;
        long t0 = System.nanoTime();
        while (!QUEUE.isEmpty() && System.nanoTime() - t0 < budget) {
            int[] c = QUEUE.poll();
            try {
                // FULL с генерацией: несгенерированный чанк создаётся и сохранится; без тикета выгрузится сам
                level.getChunkSource().getChunk(c[0], c[1], ChunkStatus.FULL, true);
            } catch (RuntimeException e) {
                LOG.warn("Прогрузка карты: чанк {},{} не сгенерирован", c[0], c[1], e);
            }
            done++;
        }
        if (QUEUE.isEmpty()) finish(level);
    }

    private static void finish(ServerLevel level) {
        level.getChunkSource().save(false); // записать сгенерированное, чтобы рендер тайлов прочёл с диска
        writeFlag(level, zoneSig);
        MapPrerender.invalidate(); // перерисовать тайлы зоны (region-файлы новее PNG-кэша)
        LOG.info("Прогрузка карты завершена: {} чанков за {} с", total, (GameClock.realMillis() - startedMs) / 1000);
    }

    private static Path flagFile(ServerLevel level) {
        return level.getServer()
                .getWorldPath(LevelResource.ROOT)
                .resolve("data")
                .resolve("pwp_map_pregen.txt");
    }

    private static String readFlag(ServerLevel level) {
        try {
            Path f = flagFile(level);
            return Files.isRegularFile(f) ? Files.readString(f).trim() : "";
        } catch (Exception e) {
            LOG.warn("Прогрузка карты: флаг не прочитан", e);
            return "";
        }
    }

    private static void writeFlag(ServerLevel level, String sig) {
        try {
            Path f = flagFile(level);
            Files.createDirectories(f.getParent());
            Files.writeString(f, sig == null ? "" : sig);
        } catch (Exception e) {
            LOG.warn("Прогрузка карты: флаг не записан", e);
        }
    }

    @SubscribeEvent
    public static void onStopped(ServerStoppedEvent event) {
        QUEUE.clear();
        total = done = 0;
    }
}
