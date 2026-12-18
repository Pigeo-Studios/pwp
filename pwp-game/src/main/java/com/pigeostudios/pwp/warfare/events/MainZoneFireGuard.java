package com.pigeostudios.pwp.warfare.events;

import com.atsuishio.superbwarfare.entity.projectile.FastThrowableProjectile;
import com.atsuishio.superbwarfare.entity.projectile.ProjectileEntity;
import com.atsuishio.superbwarfare.entity.projectile.TaserBulletEntity;
import com.pigeostudios.pwp.warfare.data.state.WarfareData;
import com.pigeostudios.pwp.warfare.data.state.WarfareKey;
import com.pigeostudios.pwp.warfare.data.state.WarfareKeys;
import com.pigeostudios.pwp.warfare.network.PacketHandler;
import com.pigeostudios.pwp.warfare.network.PacketMainZoneState;
import com.pigeostudios.pwp.warfare.network.PacketNotification;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.api.time.GameClock;
import com.tacz.guns.api.event.common.GunShootEvent;
import com.vicmatskiv.pointblank.entity.ProjectileLike;
import java.util.List;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.LogicalSide;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber.Bus;
import net.minecraftforge.network.PacketDistributor;

// Предохранитель мейн-зоны: пока игрок внутри мейн-зоны (WarfareWorldData.mainZones),
// стрельба всем оружием заблокирована. Работает серверно-авторитетно:
//   - TACZ: отменяем cancellable GunShootEvent (постится сервером ДО расхода патрона);
//   - SBW (техника, ручное, миномёт): отменяется миксином SbwFireMixin на
//     GunItem.shoot(ShootParameters) — единой точке всего SBW-огня;
//   - страховочная сеть: EntityJoinLevelEvent отменяет спавн любых летящих снарядов
//     SBW/pointblank, если их владелец в мейн-зоне (работает, даже если миксин
//     молча не применился — например, после обновления SBW).
// При блокировке игроку отправляется PacketNotification (анти-спам раз в 3 секунды),
// клиент показывает плашку в ленте уведомлений «В мейн-зоне стрельба запрещена».
@EventBusSubscriber(modid = "pwpwarfare", bus = Bus.FORGE)
public class MainZoneFireGuard {
    private static final WarfareKey<Boolean> ZONE_STATE_TAG = WarfareKeys.IN_MAIN_ZONE;
    private static final WarfareKey<Long> BLOCK_MSG_TAG = WarfareKeys.BLOCK_MSG_TICK;
    private static final long BLOCK_MSG_INTERVAL = 60L; // раз в 3 секунды

    private MainZoneFireGuard() {}

    /** Сущность в любой мейн-зоне (брошенная техника в мейне не возвращается в пул). */
    public static boolean inAnyMainZone(Entity entity) {
        return isInMainZone(entity);
    }

    // Расчёт состояния «в мейн-зоне» по координатам. Вызывается ТОЛЬКО тикером
    // (раз в полсекунды) и при логине — результат пишется в persistentData флаг.
    // В горячих путях (каждый выстрел) зоны не пересчитываются — там читается флаг.
    private static boolean isInMainZone(Entity entity) {
        if (entity == null || entity.level() == null || entity.level().isClientSide) return false;
        if (entity instanceof Player player && (player.isCreative() || player.isSpectator())) return false;
        if (!(entity.level() instanceof ServerLevel level)) return false;
        WarfareWorldData data = WarfareWorldData.get(level);
        if (data == null || data.structures.mainZones.isEmpty()) return false;
        List<WarfareWorldData.MainProtectionZone> zones = data.structures.mainZones;
        for (WarfareWorldData.MainProtectionZone zone : zones) {
            if (zone.isInside(entity.position())) return true;
        }
        return false;
    }

    // Можно ли стрелять: false — если серверный игрок в мейн-зоне или матч на паузе (MatchPauseGuard).
    // Читает готовый флаг из persistentData (никаких обходов зон на выстрел).
    // На клиенте всегда true (ServerPlayer там не бывает), поэтому миксины,
    // зарегистрированные на обеих сторонах, на клиенте безопасно no-op.
    public static boolean isFireBlocked(Entity shooter) {
        return shooter instanceof ServerPlayer sp
                && (WarfareData.of(sp).getBoolean(ZONE_STATE_TAG)
                        || MatchPauseGuard.isFrozen(sp)
                        || com.pigeostudios.pwp.warfare.server.DragService.isDragging(sp));
    }

    // Отправляет клиенту сигнал «выстрел заблокирован» не чаще раза в 3 секунды
    public static void notifyBlocked(ServerPlayer player) {
        if (player == null || player.level() == null) return;
        if (MatchPauseGuard.isFrozen(player)) {
            com.pwp.api.util.PlayerFeedback.deny(player, "pwpwarfare.pause.denied");
            return;
        }
        if (com.pigeostudios.pwp.warfare.server.DragService.isDragging(player)) {
            com.pwp.api.util.PlayerFeedback.deny(player, "pwpwarfare.drag.no_fire");
            return;
        }
        long now = GameClock.worldTicks(player.level());
        long last = WarfareData.of(player).getLong(BLOCK_MSG_TAG);
        if (now - last >= BLOCK_MSG_INTERVAL) {
            WarfareData.of(player).putLong(BLOCK_MSG_TAG, now);
            PacketHandler.INSTANCE.send(
                    PacketDistributor.PLAYER.with(() -> player),
                    new PacketNotification("safety.mainzone.blocked", (byte) 1));
        }
    }

    // TACZ: все пушки (включая пассажирские места) — отменяем выстрел до расхода патрона
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onGunShoot(GunShootEvent event) {
        if (event.getLogicalSide() != LogicalSide.SERVER) return;
        if (isFireBlocked(event.getShooter())) {
            event.setCanceled(true);
            if (event.getShooter() instanceof ServerPlayer sp) notifyBlocked(sp);
        }
    }

    // Страховочная сеть: летящие снаряды SBW/pointblank из мейн-зоны не спавнятся
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onEntityJoin(EntityJoinLevelEvent event) {
        if (event.getLevel() == null || event.getLevel().isClientSide()) return;
        Entity entity = event.getEntity();
        if (entity == null || !isFlyingRound(entity)) return;
        Entity owner = entity instanceof net.minecraft.world.entity.projectile.Projectile p ? p.getOwner() : null;
        if (isFireBlocked(owner)) {
            event.setCanceled(true);
            if (owner instanceof ServerPlayer sp) notifyBlocked(sp);
        }
    }

    // Ближний бой (нож, удар рукой/прикладом): как в Squad, оружие в мейне не работает — вражеский диверсант за 10 с
    // отсчёта зоны резал бойцов в их мейне ножом. Только прямой удар (источник = сам игрок): мины, C4 и пули, чей
    // хозяин сейчас в мейне, бьют как прежде (выстрелы из мейна закрыты onGunShoot/onEntityJoin)
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onMeleeInMain(net.minecraftforge.event.entity.living.LivingAttackEvent event) {
        if (!(event.getEntity() instanceof Player)) return;
        if (!(event.getSource().getDirectEntity() instanceof ServerPlayer attacker)) return;
        if (event.getSource().getEntity() != attacker || attacker == event.getEntity()) return;
        if (!WarfareData.of(attacker).getBoolean(ZONE_STATE_TAG)) return;
        event.setCanceled(true);
        notifyBlocked(attacker);
    }

    // Летящий боеприпас: все снаряды SBW и аддонов (FCP/VVP/DragonRise наследуют
    // базовые классы) + все снаряды pointblank (FCL-трубы). Не летящие предметы
    // (C4/Claymore/мины) не входят — это установка, а не стрельба.
    private static boolean isFlyingRound(Entity entity) {
        if (entity instanceof ProjectileLike) return true;
        if (entity instanceof FastThrowableProjectile) return true;
        if (entity instanceof ProjectileEntity) return true;
        if (entity instanceof TaserBulletEntity) return true;
        // гранаты китов — LR Tactical (осколочные, светошумовые, дымы): в мейне не бросают, как в Squad.
        // Мод — без compile-зависимости, узнаём по неймспейсу типа сущности; граната при отказе тратится
        // (пополняется там же, в мейне)
        if (entity instanceof net.minecraft.world.entity.projectile.Projectile) {
            var key = net.minecraftforge.registries.ForgeRegistries.ENTITY_TYPES.getKey(entity.getType());
            return key != null && "lrtactical".equals(key.getNamespace());
        }
        return false;
    }

    // Синхронизация клиенту состояния «в мейн-зоне» (вход/выход) раз в полсекунды
    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        MinecraftServer server = event.getServer();
        if (server == null || GameClock.serverTicks(server) % 10 != 0) return;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            boolean in = isInMainZone(player);
            boolean prev = WarfareData.of(player).getBoolean(ZONE_STATE_TAG);
            if (in != prev) {
                WarfareData.of(player).putBoolean(ZONE_STATE_TAG, in);
                PacketHandler.INSTANCE.send(PacketDistributor.PLAYER.with(() -> player), new PacketMainZoneState(in));
                // Разовое уведомление при входе в зону (лента уведомлений)
                if (in) {
                    PacketHandler.INSTANCE.send(
                            PacketDistributor.PLAYER.with(() -> player),
                            new PacketNotification("safety.mainzone.enter", (byte) 0));
                }
            }
        }
    }

    // При входе на сервер сразу отправляем актуальное состояние зоны
    @SubscribeEvent
    public static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            boolean in = isInMainZone(player);
            WarfareData.of(player).putBoolean(ZONE_STATE_TAG, in);
            PacketHandler.INSTANCE.send(PacketDistributor.PLAYER.with(() -> player), new PacketMainZoneState(in));
        }
    }

    // Возрождение: флаг зоны смерть сбрасывает (PlayerCloneRules), а тикер пересчитает лишь через ≤10 тиков —
    // возродившийся в мейне успевал выстрелить или бросить гранату. Пересчитать сразу, как при входе
    @SubscribeEvent
    public static void onPlayerRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            boolean in = isInMainZone(player);
            WarfareData.of(player).putBoolean(ZONE_STATE_TAG, in);
            PacketHandler.INSTANCE.send(PacketDistributor.PLAYER.with(() -> player), new PacketMainZoneState(in));
        }
    }
}
