package com.pigeostudios.pwp.warfare.events;

import com.pigeostudios.pwp.warfare.network.PacketHandler;
import com.pigeostudios.pwp.warfare.network.PacketPlacePing;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Видимость по сети: скин врага (фракция + кит) уходит только тем, кто его видит ({@code
 * PacketHandler.broadcastPlayerSkin}), — вошедшему в обзор позже досылаем здесь; вышедшего с сервера забываем в
 * книгах видимости и пингов (без этого карты в памяти росли с каждым новым игроком).
 */
@Mod.EventBusSubscriber(modid = "pwpwarfare")
public final class VisibilityEvents {
    private VisibilityEvents() {}

    /** Игрок вошёл в обзор другого игрока — скин того по его фракции и киту (своим он уходит всегда). */
    @SubscribeEvent
    public static void onStartTracking(PlayerEvent.StartTracking event) {
        if (event.getTarget() instanceof ServerPlayer target && event.getEntity() instanceof ServerPlayer tracker) {
            PacketHandler.sendPlayerSkin(target, tracker);
        }
    }

    @SubscribeEvent
    public static void onLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        PacketHandler.forget(event.getEntity().getUUID());
        PacketPlacePing.forget(event.getEntity().getUUID());
    }
}
