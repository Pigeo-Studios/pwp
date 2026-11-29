package com.pigeostudios.pwp.warfare.server;

import com.pigeostudios.pwp.warfare.util.PlayerFeedback;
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
 * «Запустить двигатель» из меню техники J: сервер держит запуск FCP за водителя столько тиков, сколько нужно этой машине
 * (как удержание клавиши FCP), пока игрок остаётся водителем. Вышел или пересел — запуск прерывается.
 */
@Mod.EventBusSubscriber(modid = "pwpwarfare")
public final class EngineStartService {
    private EngineStartService() {}

    private record Hold(UUID player, Entity vehicle, long until) {}

    private static final Map<UUID, Hold> HOLDS = new HashMap<>();

    /** Небольшой запас сверх времени запуска FCP (пинг, первый тик). */
    private static final int SLACK_TICKS = 20;

    static void start(ServerPlayer p, Entity v) {
        if (p.getVehicle() != v || v.getFirstPassenger() != p || FcpEngine.state(v) != FcpEngine.OFF) {
            PlayerFeedback.deny(p, "pwpwarfare.vehicle_menu.engine.driver_only");
            return;
        }
        int ticks = Math.max(20, FcpEngine.startTicks(v));
        HOLDS.put(v.getUUID(), new Hold(p.getUUID(), v, GameClock.serverTicks(p.server) + ticks + SLACK_TICKS));
        PlayerFeedback.info(p, "pwpwarfare.vehicle_menu.engine.starting");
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
                continue;
            }
            FcpEngine.holdStart(v);
        }
    }
}
