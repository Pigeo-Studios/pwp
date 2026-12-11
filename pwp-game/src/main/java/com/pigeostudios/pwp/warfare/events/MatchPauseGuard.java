package com.pigeostudios.pwp.warfare.events;

import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.api.security.AccessLevel;
import com.pwp.api.security.PwpPermissions;
import com.pwp.api.time.GameClock;
import com.pwp.api.util.PlayerFeedback;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingEntityUseItemEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;

/**
 * Пауза матча замораживает игроков на сервере (клиенту не доверяем): позиция и техника возвращаются на место
 * каждый тик, огонь (TaCZ/SBW/pointblank — через {@link MainZoneFireGuard#isFireBlocked}), предметы,
 * взаимодействие с блоками/сущностями, стройка и урон отменяются. Не заморожены наблюдатели и модераторы в
 * творческом (им управлять матчем).
 */
@EventBusSubscriber(modid = "pwpwarfare")
public final class MatchPauseGuard {
    private MatchPauseGuard() {}

    private static final String DENY_KEY = "pwpwarfare.pause.denied";
    /** Где игрок/его техника стояли в момент паузы (в памяти: пауза не переживает рестарт процесса). */
    private static final Map<UUID, Vec3> ANCHORS = new HashMap<>();

    private static final Map<UUID, Long> LAST_MSG = new HashMap<>();

    /** Часы матча без пауз (таймер возрождения стоит, пока матч на паузе). */
    private static final com.pigeostudios.pwp.warfare.match.PauseClock CLOCK =
            new com.pigeostudios.pwp.warfare.match.PauseClock();

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.START) return;
        net.minecraft.server.MinecraftServer server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
        if (server == null) return;
        ServerLevel level = server.overworld();
        CLOCK.tick(GameClock.serverTicks(server), level != null && isPaused(level));
    }

    /** Тики матча без пауз — для ожиданий, которые пауза замораживает (возрождение). */
    public static long matchTicks(net.minecraft.server.MinecraftServer server) {
        return CLOCK.now(GameClock.serverTicks(server));
    }

    public static boolean isPaused(ServerLevel level) {
        WarfareWorldData data = WarfareWorldData.get(level);
        return data != null && data.match.isPaused;
    }

    /** Заморожен ли игрок паузой (сервер). */
    public static boolean isFrozen(Entity e) {
        if (!(e instanceof ServerPlayer sp) || !(sp.level() instanceof ServerLevel level)) return false;
        if (!isPaused(level)) return false;
        if (sp.isSpectator()) return false;
        return !(sp.isCreative() && PwpPermissions.has(sp, AccessLevel.MODERATOR));
    }

    private static void deny(ServerPlayer p) {
        long now = GameClock.serverTicks(p.server);
        Long last = LAST_MSG.get(p.getUUID());
        if (last != null && now - last < 40) return;
        LAST_MSG.put(p.getUUID(), now);
        PlayerFeedback.deny(p, DENY_KEY);
    }

    @SubscribeEvent
    public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer p)) return;
        if (!isFrozen(p)) {
            if (!ANCHORS.isEmpty()) {
                ANCHORS.remove(p.getUUID());
                if (p.getRootVehicle() != p) ANCHORS.remove(p.getRootVehicle().getUUID());
            }
            return;
        }
        Entity root = p.getRootVehicle();
        if (root != p) {
            // техника: держим корень (водитель/пассажир) на месте, скорость в ноль
            Vec3 a = ANCHORS.computeIfAbsent(root.getUUID(), k -> root.position());
            root.setDeltaMovement(Vec3.ZERO);
            if (root.position().distanceToSqr(a) > 0.0025) root.teleportTo(a.x, a.y, a.z);
            return;
        }
        Vec3 a = ANCHORS.computeIfAbsent(p.getUUID(), k -> p.position());
        p.setDeltaMovement(Vec3.ZERO);
        if (p.position().distanceToSqr(a) > 0.01) {
            p.connection.teleport(a.x, a.y, a.z, p.getYRot(), p.getXRot());
        }
    }

    /** Снять якоря, когда пауза кончилась (вызывает тикер матча и переключатель паузы). */
    public static void clearAnchors() {
        ANCHORS.clear();
        LAST_MSG.clear();
    }

    private static boolean cancelIfFrozen(Event e, Entity actor) {
        if (!isFrozen(actor)) return false;
        if (e.isCancelable()) e.setCanceled(true);
        deny((ServerPlayer) actor);
        return true;
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRightClickItem(PlayerInteractEvent.RightClickItem e) {
        cancelIfFrozen(e, e.getEntity());
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock e) {
        cancelIfFrozen(e, e.getEntity());
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock e) {
        cancelIfFrozen(e, e.getEntity());
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onEntityInteract(PlayerInteractEvent.EntityInteract e) {
        cancelIfFrozen(e, e.getEntity());
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onEntityInteractSpecific(PlayerInteractEvent.EntityInteractSpecific e) {
        cancelIfFrozen(e, e.getEntity());
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onAttack(AttackEntityEvent e) {
        cancelIfFrozen(e, e.getEntity());
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onUseStart(LivingEntityUseItemEvent.Start e) {
        cancelIfFrozen(e, e.getEntity());
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onBreak(BlockEvent.BreakEvent e) {
        cancelIfFrozen(e, e.getPlayer());
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onPlace(BlockEvent.EntityPlaceEvent e) {
        if (e.getEntity() != null) cancelIfFrozen(e, e.getEntity());
    }

    /** На паузе урона нет ни у кого (взрывы, снаряды в полёте, падение). */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onLivingAttack(LivingAttackEvent e) {
        if (e.getEntity().level() instanceof ServerLevel level && isPaused(level)) e.setCanceled(true);
    }
}
