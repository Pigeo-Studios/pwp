package com.pigeostudios.pwp.warfare.server;

import com.pigeostudios.pwp.warfare.network.PacketHandler;
import com.pigeostudios.pwp.warfare.network.PacketRemoveMarker;
import com.pigeostudios.pwp.warfare.network.PacketSyncMarker;
import com.pigeostudios.pwp.warfare.world.MapMarker;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.api.time.GameClock;
import java.util.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.server.ServerLifecycleHooks;

@Mod.EventBusSubscriber
public class MarkerManager {
    private static final List<MapMarker> all = new ArrayList<>();

    /** Команда владельца маркера (считается на сервере; поле {@code team} маркера — видимость). */
    private static final Map<UUID, String> ownerTeams = new HashMap<>();

    /**
     * Ставить метки (карта, «враг здесь», приказы) может только лидер отряда или звена — {@link
     * com.pigeostudios.pwp.warfare.hud.WorldMarks#canPlace}. Проверка по реестру отрядов сервера.
     */
    public static boolean canPlace(ServerPlayer p) {
        String name = p.getScoreboardName();
        WarfareWorldData data = WarfareWorldData.get(p.serverLevel());
        for (WarfareWorldData.Squad s : data.squadRegistry.squads) {
            if (!s.members.contains(name)) continue;
            return com.pigeostudios.pwp.warfare.hud.WorldMarks.canPlace(
                    name.equals(s.leader), name.equals(s.bravoLeader) || name.equals(s.charlieLeader));
        }
        return false;
    }

    public static void add(MapMarker m) {
        all.add(m);
    }

    public static void add(MapMarker m, String ownerTeam) {
        all.add(m);
        ownerTeams.put(m.id, ownerTeam);
    }

    public static void remove(MapMarker m) {
        all.remove(m);
    }

    public static void removeById(UUID id) {
        all.removeIf(m -> m.id.equals(id));
        ownerTeams.remove(id);
    }

    public static void clearAll() {
        all.clear();
        ownerTeams.clear();
    }

    public static MapMarker findById(UUID id) {
        return all.stream().filter(m -> m.id.equals(id)).findFirst().orElse(null);
    }

    public static void broadcastToTeam(ServerPlayer player, MapMarker m) {
        String teamName = player.getTeam() != null ? player.getTeam().getName() : "";
        MinecraftServer s = ServerLifecycleHooks.getCurrentServer();
        if (s == null) return;
        for (ServerPlayer p : s.getPlayerList().getPlayers()) {
            String pt = p.getTeam() != null ? p.getTeam().getName() : "";
            if (pt.equalsIgnoreCase(teamName))
                PacketHandler.INSTANCE.send(PacketDistributor.PLAYER.with(() -> p), new PacketSyncMarker(m));
        }
    }

    public static void broadcastRemoval(UUID id) {
        PacketHandler.INSTANCE.send(PacketDistributor.ALL.noArg(), new PacketRemoveMarker(id));
    }

    public static void syncToPlayer(ServerPlayer player) {
        String teamName = player.getTeam() != null ? player.getTeam().getName() : "";
        for (MapMarker m : all) {
            if (ownerTeams.getOrDefault(m.id, m.team).equalsIgnoreCase(teamName))
                PacketHandler.INSTANCE.send(PacketDistributor.PLAYER.with(() -> player), new PacketSyncMarker(m));
        }
    }

    public static void saveTo(WarfareWorldData data) {
        data.markers.savedMarkers.clear();
        for (MapMarker m : all) {
            data.markers.savedMarkers.add(new WarfareWorldData.MarkerSnapshot(
                    m.id, m.team, m.category, m.iconType, m.pos, m.ownerUUID, m.createdAt));
        }
    }

    public static void loadFrom(WarfareWorldData data) {
        all.clear();
        for (var snap : data.markers.savedMarkers) {
            all.add(new MapMarker(
                    snap.id(),
                    snap.team(),
                    snap.category(),
                    snap.iconType(),
                    snap.pos(),
                    snap.ownerUUID(),
                    snap.createdAt()));
        }
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ServerTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        MinecraftServer s = ServerLifecycleHooks.getCurrentServer();
        if (s == null || GameClock.serverTicks(s) % 20 != 0 || s.overworld() == null) return;
        // возраст меток — в тиках мира (как createdAt и клиентский level.getGameTime())
        long now = GameClock.worldTicks(s.overworld());
        boolean changed = false;
        var it = all.iterator();
        while (it.hasNext()) {
            MapMarker m = it.next();
            if (m.isExpired(now)) {
                broadcastRemoval(m.id);
                ownerTeams.remove(m.id);
                it.remove();
                changed = true;
            }
        }
        if (changed) {
            var level = s.overworld();
            if (level != null) {
                WarfareWorldData data = WarfareWorldData.get(level);
                if (data != null) saveTo(data);
            }
        }
    }
}
