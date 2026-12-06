package com.pigeostudios.pwp.warfare.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pigeostudios.pwp.warfare.map.MapPositionBook.Change;
import com.pigeostudios.pwp.warfare.map.MapSync;
import com.pigeostudios.pwp.warfare.network.MapPlayerInfo;
import com.pigeostudios.pwp.warfare.network.PacketSyncMapPlayers;
import io.netty.buffer.Unpooled;
import java.util.List;
import java.util.UUID;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;

/** Провод меток карты: разность и ростер со снимком доходят байт в байт, а запись разности — несколько байт. */
class MapSyncWireTest {
    @Test
    void changesRoundTrip() {
        List<Change> in = List.of(
                new Change(1, true, MapSync.unit(-12345.75), MapSync.unit(29_999_000), 255, MapSync.FLAG_DOWNED),
                new Change(70_000, false, -3, 5, 0, 0),
                new Change(MapSync.ANON_ID_BASE + 2, true, 0, 0, 128, 0));
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        MapSyncService.writeChanges(buf, in);
        assertEquals(in, MapSyncService.readChanges(buf));
        assertEquals(0, buf.readableBytes());
    }

    @Test
    void walkingPlayerCostsFiveBytes() {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        // идущий за 0,2 с: ~1 блок = 4 единицы
        MapSyncService.writeChanges(buf, List.of(new Change(42, false, 4, -3, 77, 0)));
        assertEquals(1 + 5, buf.readableBytes(), "счётчик + id, флаги, dx, dz, угол");
    }

    @Test
    void rosterWithSnapshotRoundTrip() {
        MapPlayerInfo a = new MapPlayerInfo(
                "Pigeo", UUID.randomUUID(), 10, 20, 90F, 3, true, false, 1_733_000_000_000L, true, 4711, 1, "BLUE");
        a.mapId = 7;
        MapPlayerInfo b = MapPlayerInfo.anonymous(a, 0);
        List<Change> snap = List.of(new Change(7, true, 40, 80, 64, 0));
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        PacketSyncMapPlayers.encode(new PacketSyncMapPlayers(List.of(a, b), snap), buf);
        PacketSyncMapPlayers out = PacketSyncMapPlayers.decode(buf);
        assertEquals(0, buf.readableBytes());
        assertEquals(snap, out.getSnapshot());

        MapPlayerInfo ra = out.getPlayers().get(0);
        assertEquals(7, ra.mapId);
        assertEquals("Pigeo", ra.name);
        assertEquals(a.uuid, ra.uuid);
        assertEquals(3, ra.squadId);
        assertTrue(ra.isLeader);
        assertTrue(ra.inVehicle);
        assertEquals(4711, ra.vehicleId);
        assertEquals(1, ra.seatIndex);
        assertEquals(1_733_000_000_000L, ra.lastShoutTime);
        assertEquals("BLUE", ra.team);

        MapPlayerInfo rb = out.getPlayers().get(1);
        assertTrue(MapSync.anonymous(rb.mapId), "обезличенный — в своём диапазоне id");
        assertEquals("?0", rb.name);
        assertEquals(-1, rb.squadId);
        assertFalse(rb.isLeader);
        assertFalse(rb.inVehicle);
        assertEquals(-1, rb.vehicleId);
    }
}
