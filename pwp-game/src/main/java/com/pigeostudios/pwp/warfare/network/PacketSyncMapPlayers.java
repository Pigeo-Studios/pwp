package com.pigeostudios.pwp.warfare.network;

import com.pigeostudios.pwp.warfare.map.MapPositionBook;
import com.pigeostudios.pwp.warfare.server.MapSyncService;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent.Context;

/**
 * Ростер игроков карты — «кто есть кто» (ник, отряд, лидер, место в технике, вызов медика) — вместе с полным снимком
 * позиций (игроки и техника). Уходит не по таймеру, а когда ростер ключа видимости изменился, новому зрителю и при
 * смене его ключа ({@link MapSyncService}); между ростерами — только разность позиций ({@link MapSyncService.Positions}).
 * Позиции в самих записях не передаются: клиент берёт их из снимка.
 */
public class PacketSyncMapPlayers {
    private static final int MAX_ENTRIES = 512;

    private final List<MapPlayerInfo> players;
    private final List<MapPositionBook.Change> snapshot;

    public PacketSyncMapPlayers(List<MapPlayerInfo> players, List<MapPositionBook.Change> snapshot) {
        this.players = players;
        this.snapshot = snapshot;
    }

    public List<MapPlayerInfo> getPlayers() {
        return this.players;
    }

    public List<MapPositionBook.Change> getSnapshot() {
        return this.snapshot;
    }

    public static void encode(PacketSyncMapPlayers msg, FriendlyByteBuf buf) {
        int n = Math.min(MAX_ENTRIES, msg.players.size());
        buf.writeVarInt(n);
        for (int i = 0; i < n; i++) {
            MapPlayerInfo p = msg.players.get(i);
            buf.writeVarInt(p.mapId);
            buf.writeUtf(p.name, 40);
            buf.writeUUID(p.uuid);
            buf.writeVarInt(Math.max(0, p.squadId + 1));
            buf.writeByte((p.isLeader ? 1 : 0) | (p.inVehicle ? 2 : 0));
            if (p.inVehicle) {
                buf.writeVarInt(Math.max(0, p.vehicleId));
                buf.writeVarInt(Math.max(0, p.seatIndex + 1));
            }
            buf.writeVarLong(Math.max(0L, p.lastShoutTime));
            buf.writeUtf(p.team == null ? "" : p.team, 16);
        }
        MapSyncService.writeChanges(buf, msg.snapshot);
    }

    public static PacketSyncMapPlayers decode(FriendlyByteBuf buf) {
        int size = Math.min(MAX_ENTRIES, Math.max(0, buf.readVarInt()));
        List<MapPlayerInfo> list = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            int id = buf.readVarInt();
            String name = buf.readUtf(40);
            UUID uuid = buf.readUUID();
            int squad = buf.readVarInt() - 1;
            int flags = buf.readByte();
            boolean inVehicle = (flags & 2) != 0;
            int vehicleId = -1;
            int seat = -1;
            if (inVehicle) {
                vehicleId = buf.readVarInt();
                seat = buf.readVarInt() - 1;
            }
            long shout = buf.readVarLong();
            String team = buf.readUtf(16);
            MapPlayerInfo info = new MapPlayerInfo(
                    name, uuid, 0, 0, 0F, squad, (flags & 1) != 0, false, shout, inVehicle, vehicleId, seat, team);
            info.mapId = id;
            list.add(info);
        }
        return new PacketSyncMapPlayers(list, MapSyncService.readChanges(buf));
    }

    public static void handle(PacketSyncMapPlayers msg, Supplier<Context> ctx) {
        ctx.get()
                .enqueueWork(() ->
                        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> ClientPacketHandler.handleSyncMap(msg)));
        ctx.get().setPacketHandled(true);
    }
}
