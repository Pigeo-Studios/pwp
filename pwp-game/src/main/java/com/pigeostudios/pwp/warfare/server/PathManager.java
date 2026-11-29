package com.pigeostudios.pwp.warfare.server;

import com.pigeostudios.pwp.warfare.map.PathLife;
import com.pigeostudios.pwp.warfare.network.PacketHandler;
import com.pigeostudios.pwp.warfare.network.PacketPlacePath;
import com.pigeostudios.pwp.warfare.network.PacketRemovePath;
import com.pigeostudios.pwp.warfare.network.PacketSyncPath;
import com.pigeostudios.pwp.warfare.world.PathPoint;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.api.time.GameClock;
import java.util.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.server.ServerLifecycleHooks;

public class PathManager {
    public record StoredPath(
            UUID id, String owner, String team, String type, int squadNum, List<PathPoint> points, long createdAt) {}

    private static final List<StoredPath> all = new ArrayList<>();

    /**
     * Новый маршрут игрока: время — тики мира (как у клиента, {@link PathLife}); тот же автор, тип и отряд — старый
     * маршрут снимается у команды; истёкшие — выбрасываются.
     */
    public static void add(ServerPlayer player, PacketPlacePath msg) {
        long now = GameClock.worldTicks(player.serverLevel());
        String owner = player.getScoreboardName();
        List<UUID> removed = new ArrayList<>();
        all.removeIf(old -> {
            boolean drop = PathLife.expired(old.createdAt(), now)
                    || (old.team().equalsIgnoreCase(msg.team)
                            && PathLife.replaces(
                                    owner, msg.type, msg.squadNum, old.owner(), old.type(), old.squadNum()));
            if (drop) removed.add(old.id());
            return drop;
        });
        for (UUID id : removed) broadcastRemovalToTeam(player, id);
        all.add(new StoredPath(msg.pathId, owner, msg.team, msg.type, msg.squadNum, msg.points, now));
    }

    public static void removeById(UUID id) {
        all.removeIf(s -> s.id.equals(id));
    }

    public static void clearAll() {
        all.clear();
    }

    public static StoredPath findById(UUID id) {
        return all.stream().filter(s -> s.id.equals(id)).findFirst().orElse(null);
    }

    public static void broadcastToTeam(ServerPlayer player, PacketPlacePath msg) {
        String teamName = player.getTeam() != null ? player.getTeam().getName() : "";
        MinecraftServer s = ServerLifecycleHooks.getCurrentServer();
        if (s == null) return;
        StoredPath stored = findById(msg.pathId);
        long created = stored != null ? stored.createdAt() : GameClock.worldTicks(player.serverLevel());
        PacketSyncPath sync = new PacketSyncPath(msg.pathId, msg.team, msg.type, msg.squadNum, created, msg.points);
        for (ServerPlayer p : s.getPlayerList().getPlayers()) {
            String pt = p.getTeam() != null ? p.getTeam().getName() : "";
            if (pt.equalsIgnoreCase(teamName))
                PacketHandler.INSTANCE.send(PacketDistributor.PLAYER.with(() -> p), sync);
        }
    }

    public static void broadcastRemovalToTeam(ServerPlayer player, UUID pathId) {
        String teamName = player.getTeam() != null ? player.getTeam().getName() : "";
        MinecraftServer s = ServerLifecycleHooks.getCurrentServer();
        if (s == null) return;
        PacketRemovePath pkt = new PacketRemovePath(pathId);
        for (ServerPlayer p : s.getPlayerList().getPlayers()) {
            String pt = p.getTeam() != null ? p.getTeam().getName() : "";
            if (pt.equalsIgnoreCase(teamName)) PacketHandler.INSTANCE.send(PacketDistributor.PLAYER.with(() -> p), pkt);
        }
    }

    public static boolean isTeamCMD(ServerPlayer p, String team) {
        WarfareWorldData data = WarfareWorldData.get(p.serverLevel());
        if (data == null) return false;
        int cmdId = team.toUpperCase().contains("BLUE") ? data.squadRegistry.blueCMDId : data.squadRegistry.redCMDId;
        if (cmdId == -1) return false;
        String pName = p.getScoreboardName();
        for (var s : data.squadRegistry.squads) {
            if (s.id == cmdId && s.leader.equals(pName)) return true;
        }
        return false;
    }

    public static void syncToPlayer(ServerPlayer player) {
        String teamName = player.getTeam() != null ? player.getTeam().getName() : "";
        long now = GameClock.worldTicks(player.serverLevel());
        all.removeIf(p -> PathLife.expired(p.createdAt(), now));
        for (StoredPath p : all) {
            if (p.team().equalsIgnoreCase(teamName)) {
                PacketHandler.INSTANCE.send(
                        PacketDistributor.PLAYER.with(() -> player),
                        new PacketSyncPath(p.id(), p.team(), p.type(), p.squadNum(), p.createdAt(), p.points()));
            }
        }
    }

    public static void saveTo(WarfareWorldData data) {
        data.markers.savedPaths.clear();
        for (StoredPath p : all) {
            data.markers.savedPaths.add(new WarfareWorldData.PathSnapshot(
                    p.id(), p.owner(), p.team(), p.type(), p.squadNum(), p.createdAt(), new ArrayList<>(p.points())));
        }
    }

    public static void loadFrom(WarfareWorldData data) {
        all.clear();
        for (var snap : data.markers.savedPaths) {
            all.add(new StoredPath(
                    snap.id(),
                    snap.owner(),
                    snap.team(),
                    snap.type(),
                    snap.squadNum(),
                    new ArrayList<>(snap.points()),
                    snap.createdAt()));
        }
    }
}
