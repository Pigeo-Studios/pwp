package com.pigeostudios.pwp.warfare.network;

import com.pigeostudios.pwp.warfare.match.DirectRadio;
import com.pigeostudios.pwp.warfare.voicechat.WarfareVoicechatPlugin;
import com.pwp.api.net.Net;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;

/**
 * Прямая рация командира отряда ({@link DirectRadio}): клиент шлёт только адресата (id отряда,
 * {@link DirectRadio#COMMANDER} или {@link DirectRadio#OFF}); право говорить и адресата проверяет сервер на каждом
 * голосовом пакете.
 */
public record DirectVoicePacket(int target) implements Net.C2S {
    /** В самый конец канала warfare: только C→S, старому клиенту не мешает (протокол не поднимается). */
    public static int register(net.minecraftforge.network.simple.SimpleChannel ch, int id) {
        return new Net.Registrar(ch, id)
                .c2s(DirectVoicePacket.class, DirectVoicePacket::encode, DirectVoicePacket::decode)
                .nextId();
    }

    public static void encode(DirectVoicePacket m, FriendlyByteBuf b) {
        b.writeVarInt(m.target + 1);
    }

    public static DirectVoicePacket decode(FriendlyByteBuf b) {
        return new DirectVoicePacket(b.readVarInt() - 1);
    }

    @Override
    public String validate() {
        return DirectRadio.validTarget(target) ? null : "target";
    }

    @Override
    public void handle(ServerPlayer p) {
        WarfareVoicechatPlugin.setDirectTarget(p.getUUID(), target);
    }
}
