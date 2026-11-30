package com.pigeostudios.pwp.warfare.stats;

import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber.Bus;

/** Тик статистики матча: время на ролях и пачка «+XP · Лечение» ({@link MatchStatsTracker#tick}). */
@EventBusSubscriber(modid = "pwpwarfare", bus = Bus.FORGE)
public final class MatchStatsEvents {
    private MatchStatsEvents() {}

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        MatchStatsTracker.get().tick(e.getServer());
    }
}
