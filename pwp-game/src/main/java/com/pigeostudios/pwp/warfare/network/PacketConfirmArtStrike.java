package com.pigeostudios.pwp.warfare.network;

import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent.Context;

// Ответ командира на запрос поддержки лидера (имя пакета прежнее — от запроса арты): подтвердить / отклонить
public class PacketConfirmArtStrike {
    private final boolean accept;

    public PacketConfirmArtStrike(boolean accept) {
        this.accept = accept;
    }

    public static void encode(PacketConfirmArtStrike msg, FriendlyByteBuf buf) {
        buf.writeBoolean(msg.accept);
    }

    public static PacketConfirmArtStrike decode(FriendlyByteBuf buf) {
        return new PacketConfirmArtStrike(buf.readBoolean());
    }

    // Решение командира по самому старому запросу поддержки (арта, UAV, сброс, CAS) — SupportRequestService
    public static void handle(PacketConfirmArtStrike msg, Supplier<Context> ctx) {
        ctx.get().enqueueWork(() -> {
            ServerPlayer player = ctx.get().getSender();
            if (player != null) com.pigeostudios.pwp.warfare.server.SupportRequestService.answer(player, msg.accept);
        });
        ctx.get().setPacketHandled(true);
    }
}
