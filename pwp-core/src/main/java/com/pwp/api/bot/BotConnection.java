package com.pwp.api.bot;

import io.netty.channel.embedded.EmbeddedChannel;
import javax.annotation.Nullable;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundDisconnectPacket;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;

/**
 * Соединение болванчика: клиента за ним нет. Всё исходящее выбрасывается (ни трафика, ни растущей очереди), кик
 * закрывает соединение — дальше игрок уходит с сервера обычным путём. В список соединений сервера не входит, поэтому
 * тикает бота сам сервис болванчиков. Последняя строка, которую сервер «сказал» боту (чат или плашка), запоминается:
 * по ней админ видит, почему боту отказали.
 */
public final class BotConnection extends Connection {
    private Component lastReply;

    public BotConnection() {
        super(PacketFlow.SERVERBOUND);
        // канал нужен Forge (NetworkHooks читает атрибуты и pipeline); конструктор канала сам вызывает channelActive
        new EmbeddedChannel(this);
    }

    @Override
    public void send(Packet<?> packet, @Nullable PacketSendListener listener) {
        if (packet instanceof ClientboundDisconnectPacket kick) disconnect(kick.getReason());
        else if (packet instanceof ClientboundSystemChatPacket chat) lastReply = chat.content();
    }

    /** Последнее сказанное боту (и забыть); null — ничего. */
    Component takeReply() {
        Component reply = lastReply;
        lastReply = null;
        return reply;
    }
}
