package com.pigeostudios.pwp.warfare.util;

import java.util.Set;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraftforge.registries.ForgeRegistries;

/**
 * Кто из игроков нанёс урон на самом деле. Мины и C4 SBW — не {@link Projectile}, а хозяина для взрыва берут через
 * {@code level.getPlayerByUUID}: погибший (убран из мира до возрождения) так не находится, и взрыв приходит без
 * атакующего — убийство и техника никому не засчитывались. Здесь хозяин берётся из списка игроков сервера.
 */
public final class DamageOwner {
    private DamageOwner() {}

    private static final Set<String> CHARGES =
            Set.of("superbwarfare:tm_62", "superbwarfare:claymore", "superbwarfare:blu_43", "superbwarfare:c4");

    /** Установленный заряд (мина, C4): рвётся без стрелка рядом. */
    public static boolean isCharge(Entity entity) {
        if (entity == null) return false;
        ResourceLocation id = ForgeRegistries.ENTITY_TYPES.getKey(entity.getType());
        return id != null && CHARGES.contains(id.toString());
    }

    /** Игрок-виновник или null: урон не от игрока либо хозяин вышел с сервера. */
    public static ServerPlayer of(DamageSource source, MinecraftServer server) {
        Entity attacker = source.getEntity();
        if (attacker instanceof ServerPlayer player) return player;
        if (attacker instanceof Projectile projectile) {
            return projectile.getOwner() instanceof ServerPlayer owner ? owner : null;
        }
        ServerPlayer owner = chargeOwner(attacker, server);
        return owner != null ? owner : chargeOwner(source.getDirectEntity(), server);
    }

    private static ServerPlayer chargeOwner(Entity entity, MinecraftServer server) {
        if (server == null || !(entity instanceof OwnableEntity ownable) || !isCharge(entity)) return null;
        return ownable.getOwnerUUID() == null ? null : server.getPlayerList().getPlayer(ownable.getOwnerUUID());
    }
}
