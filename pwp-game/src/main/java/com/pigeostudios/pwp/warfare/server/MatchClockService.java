package com.pigeostudios.pwp.warfare.server;

import com.pigeostudios.pwp.warfare.match.MatchClock;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.api.time.GameClock;
import net.minecraft.server.MinecraftServer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Тик GO боя на сервере ({@link MatchClock#goTick}, по {@code GameClock.serverTicks}): каждый тик смотрит
 * {@code match.isGameStarted} основного мира. Прошедшее время уходит клиентам в {@code PacketSyncGameData}
 * ({@link #elapsedTicks}); клиент считает от него время боя (табло, деплой, карта, верх HUD).
 *
 * <p>Сервер перезапущен посреди боя — отсчёт с первого тика после запуска (тик GO не сохраняется в мир).
 */
@Mod.EventBusSubscriber(modid = "pwpwarfare")
public final class MatchClockService {
    private MatchClockService() {}

    private static volatile long goTick = -1L;
    private static volatile long nowTick;
    private static volatile boolean started;

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        MinecraftServer server = e.getServer();
        if (server == null) return;
        var level = server.overworld();
        if (level == null) return;
        boolean s = WarfareWorldData.get(level).match.isGameStarted;
        long now = GameClock.serverTicks(server);
        goTick = MatchClock.goTick(s, goTick, now);
        nowTick = now;
        started = s;
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent e) {
        goTick = -1L;
        started = false;
    }

    /** Прошло тиков боя ({@code -1} — боя нет или сервер не запущен в этой JVM). */
    public static long elapsedTicks() {
        return MatchClock.elapsedTicks(started, goTick, nowTick);
    }
}
