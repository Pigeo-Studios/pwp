package com.pigeostudios.pwp.warfare.network;

import com.pigeostudios.pwp.warfare.client.map.MapTracks;

// Обработчик входящих сетевых пакетов на стороне клиента
public class ClientPacketHandler {
    // Ростер игроков карты со снимком позиций: дальше точки ведёт MapTracks
    public static void handleSyncMap(PacketSyncMapPlayers msg) {
        MapTracks.onRoster(msg.getPlayers(), msg.getSnapshot());
    }
}
