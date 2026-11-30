package com.pigeostudios.pwp.warfare.events;

import com.atsuishio.superbwarfare.api.event.ProjectileHitEvent;
import com.atsuishio.superbwarfare.entity.projectile.FastThrowableProjectile;
import com.atsuishio.superbwarfare.entity.projectile.ProjectileEntity;
import com.atsuishio.superbwarfare.tools.CustomExplosion;
import com.pigeostudios.pwp.warfare.block.HubBlock;
import com.pigeostudios.pwp.warfare.block.HubBlockEntity;
import com.pigeostudios.pwp.warfare.block.RallyPointBlock;
import com.pigeostudios.pwp.warfare.build.FobDamage;
import com.pigeostudios.pwp.warfare.mixin.ExplosionAccessor;
import com.pigeostudios.pwp.warfare.stats.MatchStatsTracker;
import com.pigeostudios.pwp.warfare.util.DamageOwner;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.tacz.guns.api.event.server.AmmoHitBlockEvent;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.level.ExplosionEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Урон по радио ФОБа от взрывов (FPV, РПГ, миномёт, C4) и пуль. Только по событиям: радио берутся из реестра ФОБов,
 * мир не сканируется и тиков нет. Своя команда урона не наносит.
 */
@Mod.EventBusSubscriber(modid = "pwpwarfare")
public final class FobDamageEvents {
    private FobDamageEvents() {}

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onExplosion(ExplosionEvent.Start event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        List<WarfareWorldData.HubInfo> hubs = WarfareWorldData.get(level).structures.hubs;
        if (hubs.isEmpty()) return;

        Explosion explosion = event.getExplosion();
        Vec3 center = explosion.getPosition();
        float radius;
        float damage;
        if (explosion instanceof CustomExplosion sbw) {
            radius = sbw.getRadius();
            damage = sbw.getDamage();
        } else {
            radius = ((ExplosionAccessor) explosion).pwp$radius();
            damage = FobDamage.damageByRadius(radius);
        }

        // сначала отбор: уничтоженное радио убирает себя из реестра
        List<BlockPos> near = null;
        for (WarfareWorldData.HubInfo hub : hubs) {
            BlockPos pos = hub.pos;
            if (FobDamage.distanceToBlock(center.x, center.y, center.z, pos.getX(), pos.getY(), pos.getZ()) >= radius)
                continue;
            if (near == null) near = new ArrayList<>(2);
            near.add(pos);
        }
        if (near == null) return;

        DamageSource source = ((ExplosionAccessor) explosion).pwp$damageSource();
        Entity attacker = source != null ? source.getEntity() : null;
        for (BlockPos pos : near) {
            if (!level.isLoaded(pos) || !(level.getBlockEntity(pos) instanceof HubBlockEntity hub)) continue;
            if (ownTeam(attacker, hub)) continue;
            // кто бьёт — для очков «ФОБ разрушен» (мины и заряды покойника — тоже, DamageOwner)
            if (source != null) {
                MatchStatsTracker.get().recordStructureHit(level, pos, DamageOwner.of(source, level.getServer()));
            }
            double distance =
                    FobDamage.distanceToBlock(center.x, center.y, center.z, pos.getX(), pos.getY(), pos.getZ());
            boolean covered = covered(level, center, pos, explosion.getExploder());
            hub.takeDamage(level, FobDamage.explosion(damage, radius, distance, covered));
        }
    }

    /** Взрывом блок не сносится: прочность считает {@link #onExplosion}. */
    @SubscribeEvent
    public static void onExplosionBlocks(ExplosionEvent.Detonate event) {
        Level level = event.getLevel();
        if (level.isClientSide) return;
        event.getAffectedBlocks().removeIf(pos -> level.getBlockState(pos).getBlock() instanceof HubBlock);
        // ралли взрывом сносится: запомнить, кто взорвал (очки «ралли разрушено»)
        DamageSource source = ((ExplosionAccessor) event.getExplosion()).pwp$damageSource();
        if (source == null || level.getServer() == null) return;
        ServerPlayer culprit = null;
        for (BlockPos pos : event.getAffectedBlocks()) {
            if (!(level.getBlockState(pos).getBlock() instanceof RallyPointBlock)) continue;
            if (culprit == null) culprit = DamageOwner.of(source, level.getServer());
            if (culprit == null) return;
            MatchStatsTracker.get().recordStructureHit(level, pos, culprit);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onTaczHit(AmmoHitBlockEvent event) {
        if (!(event.getState().getBlock() instanceof HubBlock)) return;
        float damage = event.getAmmo().getDamage(event.getHitResult().getLocation());
        hit(
                event.getLevel(),
                event.getHitResult().getBlockPos(),
                event.getAmmo().getOwner(),
                damage);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onSbwHit(ProjectileHitEvent.HitBlock event) {
        if (!(event.getState().getBlock() instanceof HubBlock)) return;
        float damage = 0F;
        if (event.getProjectile() instanceof ProjectileEntity bullet) damage = bullet.getDamage();
        else if (event.getProjectile() instanceof FastThrowableProjectile shell) damage = shell.getDamage();
        hit(event.getProjectile().level(), event.getPos(), event.getOwner(), damage);
    }

    private static void hit(Level level, BlockPos pos, Entity attacker, float damage) {
        if (!(level instanceof ServerLevel server)) return;
        if (!(server.getBlockEntity(pos) instanceof HubBlockEntity hub) || ownTeam(attacker, hub)) return;
        if (attacker instanceof ServerPlayer shooter) MatchStatsTracker.get().recordStructureHit(server, pos, shooter);
        hub.takeDamage(server, FobDamage.bullet(damage));
    }

    private static boolean ownTeam(Entity attacker, HubBlockEntity hub) {
        return attacker != null
                && attacker.getTeam() != null
                && attacker.getTeam().getName().equalsIgnoreCase(hub.getTeam());
    }

    /** Один луч от взрыва к радио: попал в другой блок — взрыв за преградой. */
    private static boolean covered(ServerLevel level, Vec3 center, BlockPos pos, Entity exploder) {
        if (exploder == null) return false; // ClipContext без сущности не строится
        BlockHitResult ray = level.clip(new ClipContext(
                center.add(0, 0.25, 0),
                Vec3.atCenterOf(pos),
                ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE,
                exploder));
        return ray.getType() == HitResult.Type.BLOCK && !ray.getBlockPos().equals(pos);
    }
}
