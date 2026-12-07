package com.pigeostudios.pwp.warfare.network;

import com.pigeostudios.pwp.warfare.client.PathCache;
import com.pigeostudios.pwp.warfare.server.MarkerManager;
import java.util.UUID;
import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

public class PacketRemovePath {
    public final UUID pathId;

    public PacketRemovePath(UUID pathId) {
        this.pathId = pathId;
    }

    public static void encode(PacketRemovePath msg, FriendlyByteBuf buf) {
        buf.writeUUID(msg.pathId);
    }

    public static PacketRemovePath decode(FriendlyByteBuf buf) {
        return new PacketRemovePath(buf.readUUID());
    }

    public static void handle(PacketRemovePath msg, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> {
            if (ctx.get().getDirection().getReceptionSide().isServer()) {
                ServerPlayer p = ctx.get().getSender();
                if (p != null) MarkerManager.removePath(p, msg.pathId);
            } else {
                PathCache.serverPaths.remove(msg.pathId);
            }
        });
        ctx.get().setPacketHandled(true);
    }
}
