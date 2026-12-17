package com.pigeostudios.pwp.warfare.client.map;

import com.pigeostudios.pwp.warfare.client.ClientData;
import com.pigeostudios.pwp.warfare.map.MapPositionBook;
import com.pigeostudios.pwp.warfare.map.MapPositionBook.Change;
import com.pigeostudios.pwp.warfare.map.MapSync;
import com.pigeostudios.pwp.warfare.map.MapTrack;
import com.pigeostudios.pwp.warfare.network.MapPlayerInfo;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Где сейчас нарисовать игрока или машину на карте, миникарте и компасе — одна точка на клиенте.
 *
 * <p>Сервер шлёт позиции 5 раз в секунду и только сдвинувшихся ({@code MapSyncService}); здесь они складываются в
 * зеркало книги ({@link MapPositionBook}) и становятся целями плавных треков ({@link MapTrack}). Раз в кадр
 * ({@code RenderTickEvent} START) трек записывает текущую точку в {@link MapPlayerInfo#x}/{@code z}/{@code rot} и
 * в записи техники {@code ClientData.clientVehicles}, поэтому все, кто читает эти поля, рисуют плавно без своих правок.
 * Кто в прорисовке у клиента (есть сущность), берётся по сущности с ванильной интерполяцией — точно и без отставания.
 */
@OnlyIn(Dist.CLIENT)
@Mod.EventBusSubscriber(modid = "pwpwarfare", value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class MapTracks {
    private MapTracks() {}

    private static final MapPositionBook BOOK = new MapPositionBook();
    private static final Map<Integer, MapTrack> TRACKS = new HashMap<>();
    /**
     * Игроки в прорисовке по UUID — одна карта на все кадры (только поток рендера): наполняется в начале
     * {@link #apply} и очищается в конце, ссылки на сущности между кадрами не держит.
     */
    // CLEANUP: кадр начинается с near.clear() (алиас NEAR) и сбрасывается при выходе из мира
    private static final Map<UUID, Player> NEAR = new HashMap<>();

    /** Ростер со снимком: кто есть кто + все позиции заново. */
    public static void onRoster(List<MapPlayerInfo> roster, List<Change> snapshot) {
        // обезличенные враги нумеруются по порядку раскрытых: со сменой ростера тот же id — уже другой человек
        TRACKS.keySet().removeIf(MapSync::anonymous);
        Set<Integer> ids = BOOK.applySnapshot(snapshot);
        long now = System.nanoTime();
        for (Change c : snapshot) target(c.id(), BOOK.get(c.id()), now);
        TRACKS.keySet().retainAll(ids);

        ClientData.mapPlayers.clear();
        for (MapPlayerInfo info : roster) ClientData.mapPlayers.put(info.name, info);
        apply(Minecraft.getInstance(), 1F);
    }

    /** Разность между ростерами. */
    public static void onPositions(List<Change> changes) {
        long now = System.nanoTime();
        for (Change c : changes) target(c.id(), BOOK.apply(c), now);
    }

    private static void target(int id, MapPositionBook.Pos p, long now) {
        if (p == null) return;
        TRACKS.computeIfAbsent(id, k -> new MapTrack())
                .target(MapSync.block(p.x()), MapSync.block(p.z()), MapSync.yawDeg(p.yaw()), now);
    }

    @SubscribeEvent
    public static void onRenderTick(TickEvent.RenderTickEvent e) {
        if (e.phase != TickEvent.Phase.START) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        apply(mc, e.renderTickTime);
    }

    private static void apply(Minecraft mc, float partial) {
        long now = System.nanoTime();
        Map<UUID, Player> near = NEAR;
        near.clear();
        // ростера нет (лобби, до первого пакета) — сущности не перебираем
        if (mc.level != null && !ClientData.mapPlayers.isEmpty())
            for (Player p : mc.level.players()) near.put(p.getUUID(), p);
        try {
            applyPlayers(near, partial, now);
        } finally {
            near.clear();
        }
        applyVehicles(mc, partial, now);
    }

    private static void applyPlayers(Map<UUID, Player> near, float partial, long now) {
        for (MapPlayerInfo info : ClientData.mapPlayers.values()) {
            MapPositionBook.Pos pos = BOOK.get(info.mapId);
            if (pos != null) info.isDowned = (pos.flags() & MapSync.FLAG_DOWNED) != 0;
            Player ent = MapSync.anonymous(info.mapId) ? null : near.get(info.uuid);
            if (ent != null) {
                info.x = Mth.lerp(partial, ent.xo, ent.getX());
                info.z = Mth.lerp(partial, ent.zo, ent.getZ());
                info.rot = Mth.rotLerp(partial, ent.yRotO, ent.getYRot());
                continue;
            }
            MapTrack t = TRACKS.get(info.mapId);
            if (t != null && t.ready()) {
                info.x = t.x(now);
                info.z = t.z(now);
                info.rot = t.yaw(now);
            }
        }
    }

    private static void applyVehicles(Minecraft mc, float partial, long now) {
        if (ClientData.clientVehicles == null) return;
        for (WarfareWorldData.VehicleRecord r : ClientData.clientVehicles) {
            Entity ent = mc.level != null && r.netId >= 0 ? mc.level.getEntity(r.netId) : null;
            if (ent != null && r.uuid.equals(ent.getUUID())) {
                r.x = Mth.lerp(partial, ent.xo, ent.getX());
                r.y = Mth.lerp(partial, ent.yo, ent.getY());
                r.z = Mth.lerp(partial, ent.zo, ent.getZ());
                r.yaw = Mth.rotLerp(partial, ent.yRotO, ent.getYRot());
                continue;
            }
            MapTrack t = TRACKS.get(r.mapId);
            if (t != null && t.ready()) {
                r.x = t.x(now);
                r.z = t.z(now);
                r.yaw = t.yaw(now);
            }
        }
    }

    /** Выход с сервера: метки прошлого сервера не переезжают на следующий (лобби ↔ матч). */
    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut e) {
        BOOK.clear();
        TRACKS.clear();
        ClientData.mapPlayers.clear();
    }
}
