package com.pigeostudios.pwp.warfare.network;

import com.pigeostudios.pwp.warfare.match.SupportRequests;
import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent.Context;

// Запрос поддержки у командира с карты: тип — метка вида запроса ({@code SupportRequests.Kind.markerType})
public class PacketPlaceMapMarker {
    private final int x;
    private final int z;
    private final String type;

    public PacketPlaceMapMarker(int x, int z, String type) {
        this.x = x;
        this.z = z;
        this.type = type;
    }

    public static void encode(PacketPlaceMapMarker msg, FriendlyByteBuf buf) {
        buf.writeInt(msg.x);
        buf.writeInt(msg.z);
        buf.writeUtf(msg.type);
    }

    public static PacketPlaceMapMarker decode(FriendlyByteBuf buf) {
        return new PacketPlaceMapMarker(buf.readInt(), buf.readInt(), buf.readUtf());
    }

    // Запрос поддержки лидера у командира (арта, UAV, сброс, CAS) — общий путь SupportRequestService
    public static void handle(PacketPlaceMapMarker msg, Supplier<Context> ctx) {
        ctx.get().enqueueWork(() -> {
            ServerPlayer player = ctx.get().getSender();
            SupportRequests.Kind kind = SupportRequests.ofMarker(msg.type);
            // прочие метки — MarkerManager (ПКМ на карте); здесь только запросы поддержки
            if (player != null && kind != null) {
                com.pigeostudios.pwp.warfare.server.SupportRequestService.request(player, kind, msg.x, msg.z);
            }
        });
        ctx.get().setPacketHandled(true);
    }
}
