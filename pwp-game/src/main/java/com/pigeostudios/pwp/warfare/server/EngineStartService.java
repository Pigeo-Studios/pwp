package com.pigeostudios.pwp.warfare.server;

import com.pigeostudios.pwp.warfare.util.PlayerFeedback;
import com.pigeostudios.pwp.warfare.vehicles.EngineMenu;
import com.pigeostudios.pwp.warfare.vehicles.FcpEngine;
import com.pwp.api.time.GameClock;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Раздел «Двигатель» меню техники J ({@link EngineMenu}): пока водитель держит пункт «Запустить», сервер держит запуск
 * FCP за него (как зажатую клавишу FCP) — столько тиков, сколько нужно этой машине. Отпустил пункт ({@code
 * engine_cancel}), вышел или пересел — запуск прерывается (FCP сам сбрасывает недодержанный запуск). Прогресс для
 * кольца — {@link #progress}: по тикам удержания, 100% — только когда FCP говорит «работает».
 */
@Mod.EventBusSubscriber(modid = "pwpwarfare")
public final class EngineStartService {
    private EngineStartService() {}

    private record Hold(UUID player, Entity vehicle, long startedAt, long until) {}

    private static final Map<UUID, Hold> HOLDS = new HashMap<>();

    /** Небольшой запас сверх времени запуска FCP (пинг, первый тик). */
    private static final int SLACK_TICKS = 20;

    static boolean driver(ServerPlayer p, Entity v) {
        return p.getVehicle() == v && v.getFirstPassenger() == p;
    }

    /** Пункт раздела «Двигатель» для игрока в этой машине. */
    public static EngineMenu.Item item(ServerPlayer p, Entity v) {
        boolean in = p.getVehicle() != null && p.getVehicle().getRootVehicle() == v;
        Hold h = HOLDS.get(v.getUUID());
        boolean holding = h != null && h.player().equals(p.getUUID());
        return EngineMenu.of(in, driver(p, v), FcpEngine.state(v), holding);
    }

    /** Доля запуска 0..1 (кольцо в радиалке). */
    public static float progress(ServerPlayer p, Entity v) {
        Hold h = HOLDS.get(v.getUUID());
        long held = h == null ? 0 : GameClock.serverTicks(p.server) - h.startedAt();
        return EngineMenu.progress(FcpEngine.state(v), held, startTicks(v));
    }

    public static int startTicks(Entity v) {
        return EngineMenu.startTicks(FcpEngine.startTicks(v));
    }

    static void start(ServerPlayer p, Entity v) {
        EngineMenu.Item item = item(p, v);
        if (!EngineMenu.canStart(item)) {
            PlayerFeedback.deny(p, denyKey(item));
            return;
        }
        if (HOLDS.containsKey(v.getUUID())) return; // повторное нажатие — запуск уже идёт
        long now = GameClock.serverTicks(p.server);
        HOLDS.put(v.getUUID(), new Hold(p.getUUID(), v, now, now + startTicks(v) + SLACK_TICKS));
    }

    static void cancel(ServerPlayer p, Entity v) {
        Hold h = HOLDS.get(v.getUUID());
        if (h != null && h.player().equals(p.getUUID()) && FcpEngine.state(v) != FcpEngine.RUNNING) {
            HOLDS.remove(v.getUUID());
            PlayerFeedback.info(p, "pwpwarfare.vehicle_menu.engine.cancelled");
        }
    }

    static void stop(ServerPlayer p, Entity v) {
        EngineMenu.Item item = item(p, v);
        if (!EngineMenu.canStop(item) || !FcpEngine.canStop(v)) {
            PlayerFeedback.deny(p, denyKey(item));
            return;
        }
        HOLDS.remove(v.getUUID());
        FcpEngine.stop(v);
        PlayerFeedback.info(p, "pwpwarfare.vehicle_menu.engine.stopped");
    }

    /** Причина отказа для пункта (ключ lang). */
    public static String denyKey(EngineMenu.Item item) {
        return switch (item) {
            case NOT_DRIVER, NONE -> "pwpwarfare.vehicle_menu.engine.driver_only";
            case AUTO -> "pwpwarfare.vehicle_menu.engine.auto";
            case START, STARTING -> "pwpwarfare.vehicle_menu.engine.cant_stop";
            case STOP -> "pwpwarfare.vehicle_menu.engine.running";
        };
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ServerTickEvent e) {
        if (e.phase != TickEvent.Phase.END || HOLDS.isEmpty()) return;
        long now = GameClock.serverTicks(e.getServer());
        for (Iterator<Hold> it = HOLDS.values().iterator(); it.hasNext(); ) {
            Hold h = it.next();
            Entity v = h.vehicle();
            Entity driver = v.getFirstPassenger();
            if (!v.isAlive() || driver == null || !driver.getUUID().equals(h.player()) || now > h.until()) {
                it.remove();
                continue;
            }
            if (FcpEngine.state(v) == FcpEngine.RUNNING) {
                it.remove();
                if (driver instanceof ServerPlayer sp)
                    PlayerFeedback.info(sp, "pwpwarfare.vehicle_menu.engine.started");
                continue;
            }
            FcpEngine.holdStart(v);
        }
    }
}
