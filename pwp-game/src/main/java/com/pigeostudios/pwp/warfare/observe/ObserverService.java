package com.pigeostudios.pwp.warfare.observe;

import com.atsuishio.superbwarfare.api.event.ProjectileHitEvent;
import com.atsuishio.superbwarfare.entity.projectile.ProjectileEntity;
import com.pigeostudios.pwp.warfare.data.state.WarfareData;
import com.pigeostudios.pwp.warfare.data.state.WarfareKeys;
import com.pigeostudios.pwp.warfare.events.KitUtil;
import com.pigeostudios.pwp.warfare.match.TeamVisibility;
import com.pigeostudios.pwp.warfare.network.PacketHandler;
import com.pwp.api.bot.Bots;
import com.pwp.api.security.PwpPermissions;
import com.pwp.api.security.StaffPerm;
import com.pwp.api.time.GameClock;
import com.pwp.coreclient.network.data.AdminAction;
import com.tacz.guns.api.event.common.EntityHurtByGunEvent;
import com.tacz.guns.api.event.server.AmmoHitBlockEvent;
import com.tacz.guns.entity.EntityKineticBullet;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

/**
 * Наблюдение для модераторов: раз в 4 тика — кто где, куда смотрит, здоровье, роль, оружие и счётчики стрельбы; по
 * каждой пуле TaCZ и SBW — её путь. Получает только тот, кто подписался И прямо сейчас модератор-наблюдатель
 * ({@link PacketHandler#viewerKey} = ALL): вышел из спектатора или лишился прав — поток прекращается сам.
 * Счётчики стрельбы копятся всегда (чтобы к приходу модератора уже было на что смотреть).
 */
@Mod.EventBusSubscriber(modid = "pwpwarfare")
public final class ObserverService {
    private ObserverService() {}

    public static final String ACTION = "observer.view";
    private static final int PERIOD_TICKS = 4;

    private static final Set<UUID> SUBSCRIBERS = ConcurrentHashMap.newKeySet();
    private static final ShotBook BOOK = new ShotBook();

    static void subscribe(ServerPlayer p, boolean on) {
        if (!on) {
            SUBSCRIBERS.remove(p.getUUID());
            return;
        }
        // включение — админ-действие: права и запись в аудит
        AdminAction.runLocal(p, ACTION, StaffPerm.OBSERVE, "", () -> {
            SUBSCRIBERS.add(p.getUUID());
            return null;
        });
    }

    private static boolean eligible(ServerPlayer p) {
        return PwpPermissions.has(p, StaffPerm.OBSERVE) && TeamVisibility.ALL.equals(PacketHandler.viewerKey(p));
    }

    private static List<ServerPlayer> watchers(MinecraftServer server) {
        List<ServerPlayer> out = new ArrayList<>(2);
        for (UUID id : SUBSCRIBERS) {
            ServerPlayer p = server.getPlayerList().getPlayer(id);
            if (p != null && eligible(p)) out.add(p);
        }
        return out;
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || SUBSCRIBERS.isEmpty()) return;
        MinecraftServer server = event.getServer();
        if (GameClock.serverTicks(server) % PERIOD_TICKS != 0) return;
        for (ServerPlayer watcher : watchers(server)) {
            List<ObserverPackets.Entry> list = new ArrayList<>();
            for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                if (p == watcher || p.isSpectator() || !p.isAlive() || p.level() != watcher.level()) continue;
                list.add(entry(p));
            }
            send(watcher, new ObserverPackets.Snapshot(list));
        }
    }

    /** Последний предмет в руке игрока и его JSON-имя: тот же предмет с теми же тегами — имя не сериализуем заново. */
    private record HeldName(ItemStack stack, String json) {}

    private static final java.util.Map<UUID, HeldName> HELD_NAMES = new ConcurrentHashMap<>();

    private static String heldJson(UUID id, ItemStack held) {
        HeldName c = HELD_NAMES.get(id);
        if (c != null && ItemStack.isSameItemSameTags(c.stack(), held)) return c.json();
        String json = Component.Serializer.toJson(held.getHoverName());
        HELD_NAMES.put(id, new HeldName(held.copy(), json));
        return json;
    }

    private static ObserverPackets.Entry entry(ServerPlayer p) {
        ShotBook.Stats s = BOOK.stats(p.getUUID());
        int flags = 0;
        if (WarfareData.of(p).getBoolean(WarfareKeys.IS_DOWNED)) flags |= ObserverPackets.DOWNED;
        if (p.isPassenger()) flags |= ObserverPackets.IN_VEHICLE;
        if (s.suspicious()) flags |= ObserverPackets.SUSPICIOUS;
        if (Bots.isBot(p)) flags |= ObserverPackets.BOT;
        ItemStack held = p.getMainHandItem();
        String heldJson = held.isEmpty() ? "" : heldJson(p.getUUID(), held);
        if (heldJson.length() > 500) heldJson = "";
        String kit = KitUtil.getEffectiveKit(p);
        if (kit == null || kit.length() > 64) kit = "";
        return new ObserverPackets.Entry(
                p.getId(),
                p.getUUID(),
                p.getGameProfile().getName(),
                p.getTeam() == null ? "" : p.getTeam().getName(),
                (float) p.getX(),
                (float) p.getY(),
                (float) p.getZ(),
                p.getYHeadRot(),
                p.getXRot(),
                p.getHealth(),
                p.getMaxHealth(),
                flags,
                kit,
                heldJson,
                s.shots(),
                s.hits(),
                s.headshots());
    }

    // ---------------------------------------------------------------- пули

    private static boolean bullet(Entity e) {
        return e instanceof EntityKineticBullet || e instanceof ProjectileEntity;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onBulletJoin(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide || !bullet(event.getEntity())) return;
        if (event.getEntity() instanceof Projectile shot && shot.getOwner() instanceof ServerPlayer shooter) {
            BOOK.fired(shot.getId(), shooter.getUUID(), shot.getX(), shot.getY(), shot.getZ());
        }
    }

    @SubscribeEvent
    public static void onBulletLeave(EntityLeaveLevelEvent event) {
        if (event.getLevel().isClientSide || !bullet(event.getEntity())) return;
        Entity e = event.getEntity();
        Vec3 next = e.position().add(e.getDeltaMovement());
        ShotBook.Segment s = BOOK.finished(e.getId(), next.x, next.y, next.z);
        MinecraftServer server = event.getLevel().getServer();
        if (s == null || server == null || SUBSCRIBERS.isEmpty()) return;
        ObserverPackets.Shot packet = new ObserverPackets.Shot(
                s.shooter(),
                (float) s.x0(),
                (float) s.y0(),
                (float) s.z0(),
                (float) s.x1(),
                (float) s.y1(),
                (float) s.z1(),
                s.hitPlayer(),
                s.headshot());
        for (ServerPlayer watcher : watchers(server)) {
            if (watcher.level() == event.getLevel()) send(watcher, packet);
        }
    }

    @SubscribeEvent
    public static void onTaczHurt(EntityHurtByGunEvent.Post event) {
        if (!event.getLogicalSide().isServer() || event.getBullet() == null) return;
        Entity hurt = event.getHurtEntity();
        if (hurt == null) return;
        double y = event.isHeadShot() ? hurt.getEyeY() : hurt.getY(0.6);
        BOOK.hit(event.getBullet().getId(), hurt.getX(), y, hurt.getZ(), hurt instanceof Player, event.isHeadShot());
    }

    @SubscribeEvent
    public static void onTaczBlock(AmmoHitBlockEvent event) {
        if (event.getLevel().isClientSide) return;
        Vec3 at = event.getHitResult().getLocation();
        BOOK.hit(event.getAmmo().getId(), at.x, at.y, at.z, false, false);
    }

    @SubscribeEvent
    public static void onSbwEntity(ProjectileHitEvent.HitEntity event) {
        if (event.getProjectile().level().isClientSide) return;
        Vec3 at = event.getHitVec();
        BOOK.hit(
                event.getProjectile().getId(),
                at.x,
                at.y,
                at.z,
                event.getTarget() instanceof Player,
                event.isHeadshot());
    }

    @SubscribeEvent
    public static void onSbwBlock(ProjectileHitEvent.HitBlock event) {
        if (event.getProjectile().level().isClientSide) return;
        Vec3 at = event.getHitVec();
        BOOK.hit(event.getProjectile().getId(), at.x, at.y, at.z, false, false);
    }

    // ---------------------------------------------------------------- жизнь

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        SUBSCRIBERS.remove(event.getEntity().getUUID());
        HELD_NAMES.remove(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onStopped(ServerStoppedEvent event) {
        SUBSCRIBERS.clear();
        HELD_NAMES.clear();
        BOOK.clear();
    }

    private static void send(ServerPlayer p, Object packet) {
        PacketHandler.INSTANCE.send(PacketDistributor.PLAYER.with(() -> p), packet);
    }
}
