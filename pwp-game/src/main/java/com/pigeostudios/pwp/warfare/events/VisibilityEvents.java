package com.pigeostudios.pwp.warfare.events;

import com.pigeostudios.pwp.warfare.block.VehicleSpawnerBlockEntity;
import com.pigeostudios.pwp.warfare.network.PacketHandler;
import com.pigeostudios.pwp.warfare.network.PacketPlacePing;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.level.ChunkWatchEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Видимость по сети: скин врага (фракция + кит) уходит только тем, кто его видит ({@code
 * PacketHandler.broadcastPlayerSkin}), — вошедшему в обзор позже досылаем здесь; вышедшего с сервера забываем в
 * книгах видимости и пингов (без этого карты в памяти росли с каждым новым игроком); прогрузившему чанк — таймеры
 * спавнеров техники своей команды.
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

    /**
     * Игрок прогрузил чанк — таймеры спавнеров техники своей команды (общий тег блока несёт только команду, см. {@code
     * VehicleSpawnerBlockEntity.getUpdateTag}). Событие идёт после пакета чанка, блок на клиенте уже есть.
     */
    @SubscribeEvent
    public static void onChunkWatch(ChunkWatchEvent.Watch event) {
        ServerPlayer player = event.getPlayer();
        for (BlockEntity be : event.getChunk().getBlockEntities().values()) {
            if (be instanceof VehicleSpawnerBlockEntity spawner && spawner.seesFull(player)) {
                spawner.sendTeamData(player);
            }
        }
    }

    @SubscribeEvent
    public static void onLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        PacketHandler.forget(event.getEntity().getUUID());
        PacketPlacePing.forget(event.getEntity().getUUID());
    }
}
