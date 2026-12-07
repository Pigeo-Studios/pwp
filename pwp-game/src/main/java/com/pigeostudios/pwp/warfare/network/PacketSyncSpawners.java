package com.pigeostudios.pwp.warfare.network;

import com.pigeostudios.pwp.warfare.client.ClientData;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent.Context;

public class PacketSyncSpawners {
    private final List<WarfareWorldData.SpawnerInfo> spawners;

    public PacketSyncSpawners(List<WarfareWorldData.SpawnerInfo> spawners) {
        this.spawners = spawners;
    }

    public static void encode(PacketSyncSpawners msg, FriendlyByteBuf buf) {
        buf.writeCollection(msg.spawners, (b, s) -> {
            b.writeBlockPos(s.pos);
            b.writeUtf(s.team);
            b.writeUtf(s.type);
            b.writeInt(s.ticketPenalty);
            b.writeInt(s.respawnTime);
            b.writeLong(s.targetSpawnTick);
            b.writeBoolean(s.isAlive);
            b.writeBoolean(s.hasSpawnedOnce);
            b.writeUtf(s.category == null ? "" : s.category);
            b.writeUtf(s.vehicleName == null ? "" : s.vehicleName);
            b.writeUtf(s.vehicleId == null ? "" : s.vehicleId);
            b.writeUtf(s.displayName == null ? "" : s.displayName);
            b.writeBoolean(s.blocked);
            b.writeVarInt(s.reservedSquad);
        });
    }

    public static PacketSyncSpawners decode(FriendlyByteBuf buf) {
        return new PacketSyncSpawners(buf.readList(b -> {
            WarfareWorldData.SpawnerInfo s = new WarfareWorldData.SpawnerInfo(
                    b.readBlockPos(),
                    b.readUtf(),
                    b.readUtf(),
                    b.readInt(),
                    b.readInt(),
                    b.readLong(),
                    b.readBoolean(),
                    b.readBoolean());
            s.category = b.readUtf();
            s.vehicleName = b.readUtf();
            s.vehicleId = b.readUtf();
            s.displayName = b.readUtf();
            s.blocked = b.readBoolean();
            s.reservedSquad = b.readVarInt();
            return s;
        }));
    }

    public static void handle(PacketSyncSpawners msg, Supplier<Context> ctx) {
        ctx.get()
                .enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> {
                    ClientData.clientSpawners = msg.spawners;
                }));
        ctx.get().setPacketHandled(true);
    }
}
