package com.pigeostudios.pwp.warfare.server;

import com.pigeostudios.pwp.warfare.match.DeathInfo;
import com.pigeostudios.pwp.warfare.network.PacketHandler;
import com.pwp.api.net.Net;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.network.PacketDistributor;

/**
 * «Чем убит» (этап 10 беты): при ноке или смерти без нока сервер шлёт жертве причину, оружие/технику, расстояние и
 * азимут до стрелка. Правила видимости — {@link DeathInfo} (враг без ника, ник — только своего при тимкилле, удар
 * командира без направления). Клиент показывает на экране нока, смерти и в меню деплоя ({@code ClientDeathInfo}).
 *
 * <p>Точки вызова: {@code DownedHandler} (перед ноком) и {@code PlayerLifecycleEvents.onEntityDeath} (смерть без нока;
 * добивание/сдача из нока не перезаписывает — причина уже у клиента).
 */
public final class DeathInfoService {
    private DeathInfoService() {}

    /** В самый конец канала warfare (протокол 22). */
    public static int register(net.minecraftforge.network.simple.SimpleChannel ch, int id) {
        return new Net.Registrar(ch, id)
                .s2c(Packet.class, Packet::encode, Packet::decode)
                .nextId();
    }

    /** Игроки, которых сейчас убивает зона мейна противника (на время вызова {@link #killInEnemyMain}). */
    private static final java.util.Set<java.util.UUID> ENEMY_MAIN_KILLS = new java.util.HashSet<>();

    /**
     * Убить игрока зоной мейна противника ({@code MainZoneGuard}): смерть идёт тем же вызовом {@code kill()}, и
     * {@link #build} на {@code LivingDeathEvent} видит причину {@link DeathInfo.Cause#ENEMY_MAIN}, а не «Ранение».
     */
    public static void killInEnemyMain(ServerPlayer player) {
        ENEMY_MAIN_KILLS.add(player.getUUID());
        try {
            player.kill();
        } finally {
            ENEMY_MAIN_KILLS.remove(player.getUUID());
        }
    }

    /** Собрать и отправить жертве. Исключения не роняют урон (данные экрана — не повод сорвать нок). */
    public static void send(ServerPlayer victim, DamageSource src) {
        if (victim == null || src == null) return;
        try {
            PacketHandler.INSTANCE.send(PacketDistributor.PLAYER.with(() -> victim), build(victim, src));
        } catch (RuntimeException e) {
            com.pwp.api.util.LogOnce.warn(
                    org.slf4j.LoggerFactory.getLogger(DeathInfoService.class),
                    "death-info",
                    "Не удалось собрать «чем убит»",
                    e);
        }
    }

    static Packet build(ServerPlayer victim, DamageSource src) {
        Entity direct = src.getDirectEntity();
        Entity attacker = src.getEntity();
        if (attacker instanceof Projectile p && p.getOwner() != null) attacker = p.getOwner();
        if (attacker == null && direct instanceof Projectile p && p.getOwner() != null) attacker = p.getOwner();
        ServerPlayer shooter = attacker instanceof ServerPlayer sp ? sp : null;
        // мина/C4: хозяин не там, откуда прилетело, — «взрыв» без стороны и оружия (ник — только своего)
        boolean charge = com.pigeostudios.pwp.warfare.util.DamageOwner.isCharge(direct);
        if (charge) shooter = com.pigeostudios.pwp.warfare.util.DamageOwner.of(src, victim.server);

        boolean strike = StrikeShells.isStrike(direct);
        boolean self = shooter == victim;
        // техника: стрелок сидит в машине или задавил её корпусом (прямой источник — не снаряд и не живое)
        Entity ride = shooter != null && shooter.getRootVehicle() != shooter ? shooter.getRootVehicle() : null;
        Entity ram =
                direct != null && !(direct instanceof Projectile) && !(direct instanceof LivingEntity) ? direct : null;
        boolean vehicle = ride != null || ram != null;
        DeathInfo.Cause cause = DeathInfo.classify(
                ENEMY_MAIN_KILLS.contains(victim.getUUID()),
                src.is(DamageTypeTags.IS_FALL),
                src.is(DamageTypeTags.IS_EXPLOSION),
                strike,
                shooter != null,
                self,
                vehicle);
        if (charge && !self && cause != DeathInfo.Cause.ENEMY_MAIN) cause = DeathInfo.Cause.EXPLOSION;

        Component weapon = Component.empty();
        if (DeathInfo.showWeapon(cause) && shooter != null) {
            if (cause == DeathInfo.Cause.VEHICLE) {
                weapon = (ride != null ? ride : ram).getDisplayName();
            } else {
                ItemStack hand = shooter.getMainHandItem();
                if (!hand.isEmpty()) weapon = hand.getHoverName();
                else if (direct != null && direct != shooter) weapon = direct.getDisplayName();
            }
        }
        boolean sameTeam = shooter != null
                && !self
                && shooter.getTeam() != null
                && victim.getTeam() != null
                && shooter.getTeam().isAlliedTo(victim.getTeam());
        boolean revealName = DeathInfo.revealName(cause, sameTeam) || (charge && sameTeam);
        String killer = shooter != null && revealName ? shooter.getScoreboardName() : "";
        int meters = -1;
        int bearing = -1;
        if (shooter != null && DeathInfo.showBearing(cause)) {
            meters = DeathInfo.meters(victim.distanceTo(shooter));
            bearing = DeathInfo.bearing(shooter.getX() - victim.getX(), shooter.getZ() - victim.getZ());
        }
        return new Packet(cause.ordinal(), weapon, killer, meters, bearing);
    }

    /** Причина ({@link DeathInfo.Cause#ordinal}), оружие/техника (пусто — нет), ник своего (пусто — нет), метры и азимут (−1 — нет). */
    public record Packet(int cause, Component weapon, String killer, int meters, int bearing) implements Net.S2C {
        public static void encode(Packet m, FriendlyByteBuf b) {
            b.writeVarInt(m.cause);
            b.writeComponent(m.weapon);
            b.writeUtf(m.killer, 16);
            b.writeVarInt(m.meters + 1);
            b.writeVarInt(m.bearing + 1);
        }

        public static Packet decode(FriendlyByteBuf b) {
            return new Packet(b.readVarInt(), b.readComponent(), b.readUtf(16), b.readVarInt() - 1, b.readVarInt() - 1);
        }

        @Override
        public void handleClient() {
            com.pigeostudios.pwp.warfare.client.ClientDeathInfo.set(cause, weapon, killer, meters, bearing);
        }
    }
}
