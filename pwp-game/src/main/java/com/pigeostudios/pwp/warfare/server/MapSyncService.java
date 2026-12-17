package com.pigeostudios.pwp.warfare.server;

import com.pigeostudios.pwp.warfare.map.MapPositionBook;
import com.pigeostudios.pwp.warfare.map.MapPositionBook.Change;
import com.pigeostudios.pwp.warfare.map.MapPositionBook.Pos;
import com.pigeostudios.pwp.warfare.map.MapSync;
import com.pigeostudios.pwp.warfare.match.TeamVisibility;
import com.pigeostudios.pwp.warfare.network.MapPlayerInfo;
import com.pigeostudios.pwp.warfare.network.PacketHandler;
import com.pigeostudios.pwp.warfare.network.PacketSyncMapPlayers;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.api.net.Net;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.Packet;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.simple.SimpleChannel;

/**
 * Метки карты — игроки и техника — экономно по трафику и плавно на клиенте.
 *
 * <p>Раз в {@link MapSync#SEND_EVERY_TICKS} тиков на каждый ключ видимости ({@link PacketHandler#viewerKey}: своя
 * команда + разведка командира, наблюдателю — все) сервер собирает позиции и ростер:
 *
 * <ul>
 *   <li>ростер изменился, зритель новый или сменил ключ — ему уходит ростер с полным снимком позиций
 *       ({@link PacketSyncMapPlayers});
 *   <li>иначе — только сдвинувшиеся записи разностью ({@link Positions}, ~5 байт на запись; стоящие не шлются).
 * </ul>
 *
 * <p>Пакет собирается и кодируется один раз на ключ. Сглаживание — на клиенте ({@code client.map.MapTracks}). Техника
 * едет тем же путём: её координаты больше не гоняют {@code SyncGameData}.
 */
public final class MapSyncService {
    private MapSyncService() {}

    private static final Map<UUID, Integer> IDS = new HashMap<>();
    private static int nextId = 1;
    /** Книга на (измерение, ключ видимости). */
    private static final Map<String, MapPositionBook> BOOKS = new HashMap<>();
    /** Какую книгу и версию ростера получил зритель (respawn сохраняет id сущности — и запись). */
    private static final Map<ServerPlayer, Seen> SEEN = new WeakHashMap<>();

    private record Seen(String book, int version) {}

    /** Ростер — то, что меняется редко; equals по значению решает, слать ли его заново. */
    private record RosterEntry(
            int id,
            String name,
            UUID uuid,
            int squad,
            boolean leader,
            long shout,
            boolean inVehicle,
            int vehicleId,
            int seat,
            String team) {
        static RosterEntry of(MapPlayerInfo p) {
            return new RosterEntry(
                    p.mapId,
                    p.name,
                    p.uuid,
                    p.squadId,
                    p.isLeader,
                    p.lastShoutTime,
                    p.inVehicle,
                    p.vehicleId,
                    p.seatIndex,
                    p.team);
        }
    }

    /**
     * Короткий id метки игрока или машины: растёт с 1 и не переиспользуется за жизнь сервера (сервер — один матч),
     * поэтому чужая метка не «наследует» чужой трек на клиенте.
     */
    public static synchronized int idOf(UUID uuid) {
        Integer id = IDS.get(uuid);
        if (id == null) {
            id = nextId++;
            IDS.put(uuid, id);
        }
        return id;
    }

    /**
     * Игрок вышел — его id метки больше не нужен (карта не растёт до рестарта на долгоживущем сервере). Id не
     * переиспользуются ({@code nextId} только растёт): вернувшийся получит новый, клиенты — новый трек по ростеру.
     */
    public static synchronized void forget(UUID uuid) {
        IDS.remove(uuid);
    }

    /**
     * Рассылка тика. {@code all} — все игроки уровня ({@code GameLogicEvents.buildPlayerInfo}). Обновляет координаты
     * записей техники. Возвращает true, если у машины сменился сетевой id — тогда нужен {@code SyncGameData}, чтобы
     * клиент рисовал загруженную машину по её сущности.
     */
    public static boolean tick(ServerLevel level, WarfareWorldData data, List<MapPlayerInfo> all) {
        long now = com.pwp.api.time.GameClock.serverTicks(level.getServer());
        for (MapPlayerInfo i : all) i.mapId = idOf(i.uuid);

        boolean netChanged = false;
        List<WarfareWorldData.VehicleRecord> vehicles = data.vehicles.markedVehicles;
        for (WarfareWorldData.VehicleRecord r : vehicles) {
            r.mapId = idOf(r.uuid);
            Entity e = level.getEntity(r.uuid);
            if (e == null || !e.isAlive()) continue;
            r.x = e.getX();
            r.y = e.getY();
            r.z = e.getZ();
            r.yaw = e.getYRot();
            if (r.netId != e.getId()) {
                r.netId = e.getId();
                netChanged = true;
            }
        }

        Map<String, List<ServerPlayer>> viewers = new LinkedHashMap<>();
        for (ServerPlayer p : level.players()) {
            if (p.connection == null || com.pwp.api.bot.Bots.isBot(p)) continue;
            String key = PacketHandler.viewerKey(p);
            if (TeamVisibility.NONE.equals(key)) {
                // разность мимо него не шла — вернётся в команду, получит ростер со снимком заново
                SEEN.remove(p);
                continue;
            }
            viewers.computeIfAbsent(key, k -> new ArrayList<>()).add(p);
        }
        String dim = level.dimension().location().toString();
        for (Map.Entry<String, List<ServerPlayer>> en : viewers.entrySet()) {
            String key = en.getKey();
            List<MapPlayerInfo> visible;
            if (TeamVisibility.ALL.equals(key)) {
                visible = all;
            } else {
                visible = new ArrayList<>();
                for (MapPlayerInfo i : all) if (key.equalsIgnoreCase(i.team)) visible.add(i);
                visible.addAll(CommanderAbilities.revealedFor(
                        key, all, com.pigeostudios.pwp.warfare.events.MatchPauseGuard.matchTicks(level.getServer())));
            }
            Map<Integer, Pos> positions = new LinkedHashMap<>();
            List<RosterEntry> roster = new ArrayList<>(visible.size());
            for (MapPlayerInfo i : visible) {
                positions.put(
                        i.mapId,
                        new Pos(
                                MapSync.unit(i.x),
                                MapSync.unit(i.z),
                                MapSync.yawByte(i.rot),
                                i.isDowned ? MapSync.FLAG_DOWNED : 0));
                roster.add(RosterEntry.of(i));
            }
            for (WarfareWorldData.VehicleRecord r : vehicles) {
                if (!TeamVisibility.visible(r.team, key)) continue;
                positions.put(r.mapId, new Pos(MapSync.unit(r.x), MapSync.unit(r.z), MapSync.yawByte(r.yaw), 0));
            }

            String bookKey = dim + "|" + key;
            MapPositionBook book = BOOKS.computeIfAbsent(bookKey, k -> new MapPositionBook());
            book.offerRoster(roster);
            List<Change> changes = book.diff(positions);
            Packet<?> full = null;
            Packet<?> delta = null;
            for (ServerPlayer p : en.getValue()) {
                Seen seen = SEEN.get(p);
                if (seen == null || !seen.book.equals(bookKey) || seen.version != book.rosterVersion()) {
                    if (full == null) full = vanilla(new PacketSyncMapPlayers(visible, book.snapshot()));
                    p.connection.send(full);
                    Traffic.count(full, true);
                    SEEN.put(p, new Seen(bookKey, book.rosterVersion()));
                } else if (!changes.isEmpty()) {
                    if (delta == null) delta = vanilla(new Positions(changes));
                    p.connection.send(delta);
                    Traffic.count(delta, false);
                }
            }
        }
        Traffic.maybeLog(now);
        return netChanged;
    }

    /**
     * Замер трафика меток: клиент с сервером {@code -Dpwp.mapsync.debug=true} раз в минуту пишет в лог байты ростеров
     * и разностей (полезная нагрузка, до сжатия Minecraft).
     */
    private static final class Traffic {
        static final boolean ON = Boolean.getBoolean("pwp.mapsync.debug");
        static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(MapSyncService.class);
        static long fullBytes, deltaBytes, fullSends, deltaSends, since = -1;

        static void count(Packet<?> p, boolean full) {
            if (!ON) return;
            int n = p instanceof net.minecraft.network.protocol.game.ClientboundCustomPayloadPacket c
                    ? c.getData().readableBytes()
                    : 0;
            if (full) {
                fullBytes += n;
                fullSends++;
            } else {
                deltaBytes += n;
                deltaSends++;
            }
        }

        static void maybeLog(long now) {
            if (!ON) return;
            if (since < 0) since = now;
            if (now - since < 1200) return;
            double min = (now - since) / 1200.0;
            LOG.info(
                    "Метки карты за {} мин: ростеры {} шт / {} Б, разности {} шт / {} Б, всего {} Б/с",
                    String.format(java.util.Locale.ROOT, "%.1f", min),
                    fullSends,
                    fullBytes,
                    deltaSends,
                    deltaBytes,
                    (fullBytes + deltaBytes) / Math.max(1L, (now - since) / 20));
            fullBytes = deltaBytes = fullSends = deltaSends = 0;
            since = now;
        }
    }

    private static Packet<?> vanilla(Object msg) {
        return PacketHandler.INSTANCE.toVanillaPacket(msg, NetworkDirection.PLAY_TO_CLIENT);
    }

    // ------------------------------------------------------------ провод

    /** Записей в одном пакете не больше (защита декодера). */
    private static final int MAX_CHANGES = 4096;

    /** id, байт «абсолютно | флаги<<1», x и z zigzag-varint (абсолютно или разность), угол-байт. */
    public static void writeChanges(FriendlyByteBuf b, List<Change> list) {
        int n = Math.min(MAX_CHANGES, list.size());
        b.writeVarInt(n);
        for (int i = 0; i < n; i++) {
            Change c = list.get(i);
            b.writeVarInt(c.id());
            b.writeByte((c.absolute() ? 1 : 0) | ((c.flags() & 0x7F) << 1));
            b.writeVarInt(zig(c.x()));
            b.writeVarInt(zig(c.z()));
            b.writeByte(c.yaw());
        }
    }

    public static List<Change> readChanges(FriendlyByteBuf b) {
        int n = Math.min(MAX_CHANGES, Math.max(0, b.readVarInt()));
        List<Change> out = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            int id = b.readVarInt();
            int head = b.readUnsignedByte();
            int x = unzig(b.readVarInt());
            int z = unzig(b.readVarInt());
            int yaw = b.readUnsignedByte();
            out.add(new Change(id, (head & 1) != 0, x, z, yaw, head >>> 1));
        }
        return out;
    }

    private static int zig(int v) {
        return (v << 1) ^ (v >> 31);
    }

    private static int unzig(int n) {
        return (n >>> 1) ^ -(n & 1);
    }

    /** Разность позиций меток карты (между ростерами). */
    public record Positions(List<Change> changes) implements Net.S2C {
        public static void encode(Positions m, FriendlyByteBuf b) {
            writeChanges(b, m.changes);
        }

        public static Positions decode(FriendlyByteBuf b) {
            return new Positions(readChanges(b));
        }

        @Override
        public void handleClient() {
            com.pigeostudios.pwp.warfare.client.map.MapTracks.onPositions(changes);
        }
    }

    /** Протокол 31 — в конец канала. */
    public static int register(SimpleChannel ch, int id) {
        return new Net.Registrar(ch, id)
                .s2c(Positions.class, Positions::encode, Positions::decode)
                .nextId();
    }
}
