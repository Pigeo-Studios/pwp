package com.pigeostudios.pwp.warfare.events;

import com.pigeostudios.pwp.warfare.network.PacketHandler;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/**
 * Склейка полной рассылки SyncGameData по измерению. Изменения матча за тик (захват, техника, ралли, вход игрока…)
 * раньше слали каждый свой полный пакет всем; теперь измерение помечается, и в начале/конце серверного тика уходит
 * один пакет с итоговым состоянием (GameLogicEvents.onServerTick). Вызов не с серверного потока — сразу, как раньше.
 *
 * <p>Флаги убыли тикетов и заблокированных ралли — всегда текущие по измерению (GameLogicEvents.last*Map), а не
 * {@code false}, как раньше слали все рассылки, кроме проверки раз в секунду (плашка убыли мигала). На паузе тикеты
 * не убывают — флаг убыли {@code false} (иначе синк самой постановки паузы зажигал плашку на всю паузу).
 */
public final class MatchSyncBatch {
    // ServerLevel не переопределяет equals — ключ по экземпляру; только серверный поток
    private static final Map<ServerLevel, WarfareWorldData> PENDING = new LinkedHashMap<>();

    private MatchSyncBatch() {}

    /** Пометить измерение: полный SyncGameData всем его игрокам уйдёт один раз в конце тика. */
    public static void request(ServerLevel level, WarfareWorldData data) {
        if (!level.getServer().isSameThread()) {
            sendNow(level, data);
            return;
        }
        PENDING.put(level, data);
    }

    /** Отправить всем игрокам измерения сейчас (с текущими флагами измерения). */
    public static void sendNow(ServerLevel level, WarfareWorldData data) {
        PacketHandler.sendSync(
                level.players(),
                data,
                bleed(level, data, true),
                bleed(level, data, false),
                blocked(level, true),
                blocked(level, false));
    }

    /** Одному игроку сейчас (вход: клиенту состояние матча нужно до пакетов отрядов и подготовки). */
    public static void sendNow(ServerPlayer player, WarfareWorldData data) {
        ServerLevel level = player.serverLevel();
        PacketHandler.sendSync(
                List.of(player),
                data,
                bleed(level, data, true),
                bleed(level, data, false),
                blocked(level, true),
                blocked(level, false));
    }

    /** Разослать помеченные измерения. Только серверный поток. */
    static void flush() {
        if (PENDING.isEmpty()) return;
        // отправка не помечает заново, но копия — на случай будущих побочных вызовов
        Map<ServerLevel, WarfareWorldData> batch = new LinkedHashMap<>(PENDING);
        PENDING.clear();
        batch.forEach(MatchSyncBatch::sendNow);
    }

    private static String dimKey(ServerLevel level) {
        return level.dimension().location().toString();
    }

    private static boolean bleed(ServerLevel level, WarfareWorldData data, boolean blue) {
        if (data != null && data.match.isPaused) return false;
        return (blue ? GameLogicEvents.lastBlueBleedMap : GameLogicEvents.lastRedBleedMap)
                .getOrDefault(dimKey(level), false);
    }

    private static boolean blocked(ServerLevel level, boolean blue) {
        return (blue ? GameLogicEvents.lastBlueBlockedMap : GameLogicEvents.lastRedBlockedMap)
                .getOrDefault(dimKey(level), false);
    }
}
