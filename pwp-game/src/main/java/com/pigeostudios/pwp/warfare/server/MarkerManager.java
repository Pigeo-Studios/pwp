package com.pigeostudios.pwp.warfare.server;

import com.pigeostudios.pwp.warfare.map.MapMarks;
import com.pigeostudios.pwp.warfare.network.PacketHandler;
import com.pigeostudios.pwp.warfare.network.PacketRemoveMarker;
import com.pigeostudios.pwp.warfare.network.PacketRemovePath;
import com.pigeostudios.pwp.warfare.network.PacketSyncMarker;
import com.pigeostudios.pwp.warfare.network.PacketSyncPath;
import com.pigeostudios.pwp.warfare.world.MapMarker;
import com.pigeostudios.pwp.warfare.world.PathPoint;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.api.time.GameClock;
import com.pwp.api.util.PlayerFeedback;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.server.ServerLifecycleHooks;

/**
 * Метки карты и пути — одна серверная точка входа (правила — {@link MapMarks}): поставить, снять (автор или командир),
 * погасить по сроку, сохранить в мир, разослать своей команде. Пакеты, радиалка «враг здесь» и вход игрока зовут
 * только её. Приказы отряда живут в отряде ({@code Squad.marker}), запрос арты — в очереди арты, но сроки и яркость у них
 * тоже из {@link MapMarks}.
 */
@Mod.EventBusSubscriber(modid = "pwpwarfare")
public final class MarkerManager {
    private MarkerManager() {}

    /** Путь на сервере: время — тики мира (как у клиента). */
    public record StoredPath(
            UUID id, String owner, String team, String type, int squadNum, List<PathPoint> points, long createdAt) {}

    private static final List<MapMarker> marks = new ArrayList<>();
    private static final List<StoredPath> paths = new ArrayList<>();

    /** Живых меток одного автора не больше: новая сверх лимита снимает его самую старую (как в Squad). */
    static final int MARKS_PER_AUTHOR = 12;

    /** Антиспам: меток — пачка 6, дальше одна за 0,5 с; путей — пачка 3, дальше один за секунду. */
    private static final PacketThrottle MARK_SPAM = new PacketThrottle(6, 500);

    private static final PacketThrottle PATH_SPAM = new PacketThrottle(3, 1000);

    // ───── Кто ─────

    /** Ставить метки, пути и приказы — лидер отряда или звена ({@link MapMarks#canPlace}), по реестру отрядов сервера. */
    public static boolean canPlace(ServerPlayer p) {
        if (stateDenyKey(p) != null) return false;
        String name = p.getScoreboardName();
        WarfareWorldData data = WarfareWorldData.get(p.serverLevel());
        for (WarfareWorldData.Squad s : data.squadRegistry.squads) {
            if (!s.members.contains(name)) continue;
            return MapMarks.canPlace(name.equals(s.leader), name.equals(s.bravoLeader) || name.equals(s.charlieLeader));
        }
        return false;
    }

    /**
     * Мёртвый, раненый, наблюдатель и замороженный паузой команде ничего не рисуют (метки, пути, пинги): причина
     * отказа (ключ lang) или {@code null} — состояние позволяет.
     */
    public static String stateDenyKey(ServerPlayer p) {
        if (com.pigeostudios.pwp.warfare.events.MatchPauseGuard.isFrozen(p)) return "pwpwarfare.pause.denied";
        if (p.isDeadOrDying() || p.isSpectator() || com.pigeostudios.pwp.warfare.util.Downed.is(p))
            return "pwpwarfare.msg.marker.cant_now";
        return null;
    }

    /** Командир команды {@code team}: лидер её отряда-штаба. */
    public static boolean isCommander(ServerPlayer p, String team) {
        WarfareWorldData data = WarfareWorldData.get(p.serverLevel());
        if (data == null || team == null) return false;
        int cmdId = team.toUpperCase(Locale.ROOT).contains("BLUE")
                ? data.squadRegistry.blueCMDId
                : data.squadRegistry.redCMDId;
        if (cmdId == -1) return false;
        String name = p.getScoreboardName();
        for (var s : data.squadRegistry.squads) if (s.id == cmdId && s.leader.equals(name)) return true;
        return false;
    }

    private static String teamOf(ServerPlayer p) {
        return p.getTeam() != null ? p.getTeam().getName() : "";
    }

    // ───── Метки ─────

    /**
     * Поставить метку от игрока: право ({@link #canPlace}), сторона/цвет — {@link MapMarks#side} по категории и роли
     * (жёлтую ставит только командир), команда — с сервера. Видна всей команде, гаснет сама.
     */
    public static void placeMark(ServerPlayer p, String category, String icon, BlockPos pos) {
        if (!canPlace(p)) {
            PlayerFeedback.deny(p, "pwpwarfare.msg.marker.leaders_only");
            return;
        }
        String team = teamOf(p);
        if (team.isEmpty()) {
            PlayerFeedback.deny(p, "pwpwarfare.msg.marker.no_team");
            return;
        }
        if (category == null || icon == null || category.length() > 32 || icon.length() > 32 || pos == null) return;
        MapMarks.Side side = MapMarks.side(category, isCommander(p, team));
        // значок — из списка своей стороны (MapMarks): чужое — битый пакет
        if (!MapMarks.iconAllowed(side, icon)) return;
        // за границей мира метке не место — битый пакет
        if (!p.serverLevel().getWorldBorder().isWithinBounds(pos)) return;
        if (!MARK_SPAM.allow(p)) return;
        dropOldestOverLimit(p.getUUID());
        // время меток — тики мира: метки сохраняются в SavedData, а клиент считает возраст по level.getGameTime()
        MapMarker m = new MapMarker(
                UUID.randomUUID(),
                side.wire,
                category,
                icon,
                pos,
                p.getUUID(),
                GameClock.worldTicks(p.serverLevel()),
                team);
        // предел живых меток автора: лишние — самые старые (список в порядке постановки)
        int drop = MapMarks.overflow(
                (int) marks.stream()
                        .filter(o -> p.getUUID().equals(o.ownerUUID))
                        .count(),
                MapMarks.MAX_MARKS_PER_PLAYER);
        for (Iterator<MapMarker> it = marks.iterator(); drop > 0 && it.hasNext(); ) {
            MapMarker old = it.next();
            if (!p.getUUID().equals(old.ownerUUID)) continue;
            it.remove();
            sendToTeam(old.ownerTeam, new PacketRemoveMarker(old.id));
            drop--;
        }
        marks.add(m);
        sendToTeam(team, new PacketSyncMarker(m));
        StaffLog.markAdded(p, side.wire, icon, pos);
    }

    /** Лимит {@link #MARKS_PER_AUTHOR}: перед новой меткой снять самые старые метки автора сверх лимита. */
    private static void dropOldestOverLimit(UUID author) {
        int own = 0;
        for (MapMarker m : marks) if (author.equals(m.ownerUUID)) own++;
        // список — в порядке постановки: первые найденные — самые старые
        for (Iterator<MapMarker> it = marks.iterator(); own >= MARKS_PER_AUTHOR && it.hasNext(); ) {
            MapMarker m = it.next();
            if (!author.equals(m.ownerUUID)) continue;
            it.remove();
            own--;
            sendToTeam(m.ownerTeam, new PacketRemoveMarker(m.id));
        }
    }

    /** Снять метку: автор или командир ({@link MapMarks#canRemove}). */
    public static void removeMark(ServerPlayer p, UUID id) {
        MapMarker m = findMark(id);
        if (m == null) return;
        // автор, ушедший в другую команду, чужую (бывшую свою) метку уже не снимает
        boolean sameTeam = teamOf(p).equalsIgnoreCase(m.ownerTeam);
        if (!MapMarks.canRemove(sameTeam && p.getUUID().equals(m.ownerUUID), isCommander(p, m.ownerTeam))) {
            PlayerFeedback.deny(p, "pwpwarfare.msg.marker.not_owner");
            return;
        }
        marks.remove(m);
        sendToTeam(m.ownerTeam, new PacketRemoveMarker(id));
        StaffLog.markRemoved(p, m.iconType, String.valueOf(m.ownerUUID), m.pos);
    }

    public static MapMarker findMark(UUID id) {
        for (MapMarker m : marks) if (m.id.equals(id)) return m;
        return null;
    }

    // ───── Пути ─────

    /**
     * Новый путь игрока: право, тип — {@link MapMarks#pathType} (жёлтые — только командиру), команда — с сервера; тот
     * же автор, тип и отряд — старый путь снимается ({@link MapMarks#replaces}).
     */
    public static void placePath(ServerPlayer p, UUID id, String requestedType, int squadNum, List<PathPoint> points) {
        if (!canPlace(p)) {
            PlayerFeedback.deny(p, "pwpwarfare.msg.marker.leaders_only");
            return;
        }
        String team = teamOf(p);
        if (team.isEmpty() || id == null || points == null || points.size() < 2) return;
        if (points.size() > MapMarks.PATH_MAX_POINTS) return;
        // точки — конечные и в границе мира, длина — по правилу карты (клиент проверяет то же, иначе — битый пакет)
        var border = p.serverLevel().getWorldBorder();
        double length = 0;
        PathPoint prev = null;
        for (PathPoint pt : points) {
            if (pt == null || !Double.isFinite(pt.x) || !Double.isFinite(pt.z) || !border.isWithinBounds(pt.x, pt.z))
                return;
            if (prev != null) length += Math.hypot(pt.x - prev.x, pt.z - prev.z);
            prev = pt;
        }
        if (!MapMarks.pathLengthOk(length)) return;
        if (!PATH_SPAM.allow(p)) return;
        String type = MapMarks.pathType(requestedType, isCommander(p, team));
        if (type == null || findPath(id) != null) return;
        long now = GameClock.worldTicks(p.serverLevel());
        String owner = p.getScoreboardName();
        paths.removeIf(old -> {
            boolean drop = MapMarks.expired(MapMarks.Kind.PATH, old.createdAt(), now)
                    || (old.team().equalsIgnoreCase(team)
                            && MapMarks.replaces(owner, type, squadNum, old.owner(), old.type(), old.squadNum()));
            if (drop) sendToTeam(old.team(), new PacketRemovePath(old.id()));
            return drop;
        });
        // предел живых путей автора (squadNum приходит от клиента — без предела путей было сколько угодно)
        int drop = MapMarks.overflow(
                (int) paths.stream().filter(o -> owner.equals(o.owner())).count(), MapMarks.MAX_PATHS_PER_PLAYER);
        for (Iterator<StoredPath> it = paths.iterator(); drop > 0 && it.hasNext(); ) {
            StoredPath old = it.next();
            if (!owner.equals(old.owner())) continue;
            it.remove();
            sendToTeam(old.team(), new PacketRemovePath(old.id()));
            drop--;
        }
        StoredPath path = new StoredPath(id, owner, team, type, squadNum, List.copyOf(points), now);
        paths.add(path);
        sendToTeam(team, sync(path));
        PathPoint first = points.get(0);
        StaffLog.pathAdded(p, type, squadNum, points.size(), BlockPos.containing(first.x, 64, first.z));
    }

    /** Снять путь — как метку: автор или командир. */
    public static void removePath(ServerPlayer p, UUID id) {
        StoredPath path = findPath(id);
        if (path == null) return;
        boolean sameTeam = teamOf(p).equalsIgnoreCase(path.team());
        if (!MapMarks.canRemove(sameTeam && path.owner().equals(p.getScoreboardName()), isCommander(p, path.team()))) {
            PlayerFeedback.deny(p, "pwpwarfare.msg.marker.not_owner");
            return;
        }
        paths.remove(path);
        sendToTeam(path.team(), new PacketRemovePath(id));
        StaffLog.pathRemoved(p, path.type(), path.owner());
    }

    public static StoredPath findPath(UUID id) {
        for (StoredPath s : paths) if (s.id().equals(id)) return s;
        return null;
    }

    private static PacketSyncPath sync(StoredPath p) {
        return new PacketSyncPath(p.id(), p.team(), p.type(), p.squadNum(), p.createdAt(), p.points());
    }

    // ───── Рассылка ─────

    /** Метки и пути — только своей команде (как в Squad; врагу — никогда). */
    private static void sendToTeam(String team, Object packet) {
        MinecraftServer s = ServerLifecycleHooks.getCurrentServer();
        if (s == null || team == null || team.isEmpty()) return;
        for (ServerPlayer p : s.getPlayerList().getPlayers())
            if (teamOf(p).equalsIgnoreCase(team))
                PacketHandler.INSTANCE.send(PacketDistributor.PLAYER.with(() -> p), packet);
    }

    /**
     * Игрок уходит из команды {@code oldTeam}: её метки и пути у его клиента снимаются — иначе после смены стороны он
     * видел бы план бывшей (теперь вражеской) команды.
     */
    public static void forgetTeam(ServerPlayer player, String oldTeam) {
        if (oldTeam == null || oldTeam.isEmpty()) return;
        for (MapMarker m : marks)
            if (oldTeam.equalsIgnoreCase(m.ownerTeam))
                PacketHandler.INSTANCE.send(PacketDistributor.PLAYER.with(() -> player), new PacketRemoveMarker(m.id));
        for (StoredPath p : paths)
            if (oldTeam.equalsIgnoreCase(p.team()))
                PacketHandler.INSTANCE.send(PacketDistributor.PLAYER.with(() -> player), new PacketRemovePath(p.id()));
    }

    /** Вход/смена команды: все живые метки и пути своей команды. */
    public static void syncToPlayer(ServerPlayer player) {
        String team = teamOf(player);
        if (team.isEmpty()) return;
        for (MapMarker m : marks)
            if (team.equalsIgnoreCase(m.ownerTeam))
                PacketHandler.INSTANCE.send(PacketDistributor.PLAYER.with(() -> player), new PacketSyncMarker(m));
        for (StoredPath p : paths)
            if (team.equalsIgnoreCase(p.team()))
                PacketHandler.INSTANCE.send(PacketDistributor.PLAYER.with(() -> player), sync(p));
    }

    // ───── Сохранение ─────

    public static void clearAll() {
        marks.clear();
        paths.clear();
    }

    public static void saveTo(WarfareWorldData data) {
        data.markers.savedMarkers.clear();
        for (MapMarker m : marks)
            data.markers.savedMarkers.add(new WarfareWorldData.MarkerSnapshot(
                    m.id, m.team, m.category, m.iconType, m.pos, m.ownerUUID, m.createdAt, m.ownerTeam));
        data.markers.savedPaths.clear();
        for (StoredPath p : paths)
            data.markers.savedPaths.add(new WarfareWorldData.PathSnapshot(
                    p.id(), p.owner(), p.team(), p.type(), p.squadNum(), p.createdAt(), new ArrayList<>(p.points())));
    }

    public static void loadFrom(WarfareWorldData data) {
        marks.clear();
        for (var s : data.markers.savedMarkers)
            marks.add(new MapMarker(
                    s.id(),
                    s.team(),
                    s.category(),
                    s.iconType(),
                    s.pos(),
                    s.ownerUUID(),
                    s.createdAt(),
                    s.ownerTeam()));
        paths.clear();
        for (var s : data.markers.savedPaths)
            paths.add(new StoredPath(
                    s.id(), s.owner(), s.team(), s.type(), s.squadNum(), List.copyOf(s.points()), s.createdAt()));
    }

    // ───── Срок жизни ─────

    /** Раз в секунду: истёкшие метки и пути снимаются у команды и из сохранения. */
    @SubscribeEvent
    public static void onTick(TickEvent.ServerTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        MinecraftServer s = ServerLifecycleHooks.getCurrentServer();
        if (s == null || GameClock.serverTicks(s) % 20 != 0 || s.overworld() == null) return;
        long now = GameClock.worldTicks(s.overworld());
        boolean changed = marks.removeIf(m -> {
            boolean drop = MapMarks.expired(MapMarks.Kind.MARK, m.createdAt, now);
            if (drop) sendToTeam(m.ownerTeam, new PacketRemoveMarker(m.id));
            return drop;
        });
        changed |= paths.removeIf(p -> {
            boolean drop = MapMarks.expired(MapMarks.Kind.PATH, p.createdAt(), now);
            if (drop) sendToTeam(p.team(), new PacketRemovePath(p.id()));
            return drop;
        });
        if (changed) {
            WarfareWorldData data = WarfareWorldData.get(s.overworld());
            if (data != null) saveTo(data);
        }
    }
}
