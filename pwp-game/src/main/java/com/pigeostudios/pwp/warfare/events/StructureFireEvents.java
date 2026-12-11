package com.pigeostudios.pwp.warfare.events;

import com.atsuishio.superbwarfare.api.event.ProjectileHitEvent;
import com.atsuishio.superbwarfare.entity.projectile.AerialBombEntity;
import com.atsuishio.superbwarfare.entity.projectile.CannonShellEntity;
import com.atsuishio.superbwarfare.entity.projectile.FastThrowableProjectile;
import com.atsuishio.superbwarfare.entity.projectile.GrapeshotEntity;
import com.atsuishio.superbwarfare.entity.projectile.GunGrenadeEntity;
import com.atsuishio.superbwarfare.entity.projectile.MediumRocketEntity;
import com.atsuishio.superbwarfare.entity.projectile.MissileProjectile;
import com.atsuishio.superbwarfare.entity.projectile.MortarShellEntity;
import com.atsuishio.superbwarfare.entity.projectile.ProjectileEntity;
import com.atsuishio.superbwarfare.entity.projectile.RpgRocketStandardEntity;
import com.atsuishio.superbwarfare.entity.projectile.RpgRocketTBGEntity;
import com.atsuishio.superbwarfare.entity.projectile.SmallCannonShellEntity;
import com.atsuishio.superbwarfare.entity.projectile.SmallRocketEntity;
import com.atsuishio.superbwarfare.tools.CustomExplosion;
import com.pigeostudios.pwp.warfare.block.BarbedWireBlockEntity;
import com.pigeostudios.pwp.warfare.block.HubBlock;
import com.pigeostudios.pwp.warfare.block.HubBlockEntity;
import com.pigeostudios.pwp.warfare.block.RallyPointBlock;
import com.pigeostudios.pwp.warfare.block.VehicleStationBlockEntity;
import com.pigeostudios.pwp.warfare.block.WallBlockEntity;
import com.pigeostudios.pwp.warfare.build.FobDamage;
import com.pigeostudios.pwp.warfare.build.StructureFire;
import com.pigeostudios.pwp.warfare.build.StructureFire.Caliber;
import com.pigeostudios.pwp.warfare.build.StructureFire.Target;
import com.pigeostudios.pwp.warfare.config.WarfareConfig;
import com.pigeostudios.pwp.warfare.mixin.ExplosionAccessor;
import com.pigeostudios.pwp.warfare.stats.MatchStatsTracker;
import com.pigeostudios.pwp.warfare.util.DamageOwner;
import com.pwp.api.time.GameClock;
import com.tacz.guns.api.event.server.AmmoHitBlockEvent;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.level.ExplosionEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Огонь по постройкам PWP (рация ФОБа, стены, колючка, станция техники) — правило {@link StructureFire}. Прямое
 * попадание снаряда/пули считается по калибру, взрыв снаряда задевает соседние постройки осколками, взрыв без калибра
 * (FPV, C4, миномёт, бомба) — по силе. Своя команда урона не наносит. Только по событиям: тиков и сканов мира нет,
 * постройки рядом со взрывом берутся из блок-сущностей загруженных чанков.
 */
@Mod.EventBusSubscriber(modid = "pwpwarfare")
public final class StructureFireEvents {
    private StructureFireEvents() {}

    /** Дальше этого радиуса постройки не ищем (бомба Mk84 — 40). */
    private static final double MAX_SCAN_RADIUS = 48;

    /**
     * Постройки, в которые снаряд уже попал прямо: второй блок той же стены (снаряд прошивает) и его же взрыв её второй
     * раз не бьют. Запись живёт {@link #DIRECT_TTL} тиков.
     */
    private static final Map<Integer, Set<Long>> DIRECT = new HashMap<>();

    private static final Map<Integer, Long> DIRECT_AT = new HashMap<>();

    private static final long DIRECT_TTL = 100;

    private static long directTick = Long.MIN_VALUE;

    /** Постройка под огнём: что это, её блок-сущность и ключ (у многоблочной стены — один на всю). */
    private record Hit(Target target, BlockEntity be, String team, long key) {}

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onExplosion(ExplosionEvent.Start event) {
        if (event.isCanceled() || !(event.getLevel() instanceof ServerLevel level)) return;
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
        if (radius <= 0) return;

        Entity exploder = explosion.getExploder();
        Caliber caliber = exploder != null ? caliberOf(exploder) : null;
        Set<Long> already = exploder != null ? directHits(level).get(exploder.getId()) : null;
        Map<Long, Hit> near = new HashMap<>();
        Map<Long, Double> distance = new HashMap<>();
        collectNear(level, center, Math.min(radius, MAX_SCAN_RADIUS), near, distance);
        if (near.isEmpty()) return;

        DamageSource source = ((ExplosionAccessor) explosion).pwp$damageSource();
        Entity attacker = source != null ? source.getEntity() : null;
        ServerPlayer culprit = null;
        for (Hit hit : near.values()) {
            if (already != null && already.contains(hit.key)) continue;
            if (ownTeam(attacker, hit.team)) continue;
            double d = distance.get(hit.key);
            boolean covered = shielded(hit.target) && covered(level, center, hit.be.getBlockPos(), exploder);
            if (hit.target == Target.FOB_RADIO) {
                // кто бьёт — для очков «ФОБ разрушен» (мины и заряды покойника — тоже, DamageOwner)
                if (source != null && culprit == null) culprit = DamageOwner.of(source, level.getServer());
                if (culprit != null) MatchStatsTracker.get().recordStructureHit(level, hit.be.getBlockPos(), culprit);
            }
            if (caliber != null) {
                apply(level, hit, StructureFire.splash(hit.target, caliber, radius, d, covered), 0F);
            } else if (hit.target == Target.FOB_RADIO) {
                apply(level, hit, 0F, FobDamage.explosion(damage, radius, d, covered));
            } else {
                apply(level, hit, StructureFire.blast(hit.target, damage, radius, d, covered), 0F);
            }
        }
    }

    /** Взрывом блок рации не сносится: прочность считает {@link #onExplosion}. */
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
        float damage = event.getAmmo().getDamage(event.getHitResult().getLocation());
        directHit(
                event.getLevel(),
                event.getHitResult().getBlockPos(),
                event.getAmmo().getOwner(),
                StructureFire.gunBullet(damage),
                -1);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onSbwHit(ProjectileHitEvent.HitBlock event) {
        Entity projectile = event.getProjectile();
        Caliber caliber = caliberOf(projectile);
        if (caliber == null) return; // мина, бомба: бьёт своим взрывом
        directHit(projectile.level(), event.getPos(), event.getOwner(), caliber, projectile.getId());
        // КПВТ и бронебойный автопушки точат блок мира, в который попали (фугас — своим взрывом)
        if (projectile.level() instanceof ServerLevel server)
            com.pwp.blastprotection.util.BlastGuard.directWear(server, event.getPos(), caliber);
    }

    /**
     * Калибр снаряда SBW (и снарядов FCP/vvp на его классах); null — бьёт только взрывом (миномёт, авиабомба). Обновил
     * SBW или FCP — сверь классы снарядов и числа урона в {@code data/fcp/sbw/vehicles}.
     */
    public static Caliber caliberOf(Entity e) {
        if (e instanceof ProjectileEntity bullet) return StructureFire.sbwBullet(bullet.getDamage());
        if (e instanceof GrapeshotEntity) return Caliber.SMALL_ARMS;
        if (e instanceof SmallCannonShellEntity s)
            return StructureFire.autocannon(s.getDamage(), s.getExplosionDamage());
        if (e instanceof CannonShellEntity c) return StructureFire.tankShell(c.getExplosionRadius());
        if (e instanceof GunGrenadeEntity) return Caliber.GRENADE_40;
        if (e instanceof MissileProjectile
                || e instanceof RpgRocketStandardEntity
                || e instanceof RpgRocketTBGEntity
                || e instanceof SmallRocketEntity
                || e instanceof MediumRocketEntity) return Caliber.MISSILE;
        if (e instanceof MortarShellEntity || e instanceof AerialBombEntity) return null;
        if (e instanceof FastThrowableProjectile f && f.getDamage() > 0)
            return StructureFire.unknownShell(f.getDamage(), f.getExplosionDamage());
        return null;
    }

    private static void directHit(Level level, BlockPos pos, Entity attacker, Caliber caliber, int projectileId) {
        if (caliber == Caliber.SMALL_ARMS) return; // стрелковое постройки не берёт: без поиска блок-сущности
        if (!(level instanceof ServerLevel server) || !server.isLoaded(pos)) return;
        Hit hit = resolve(server.getBlockEntity(pos));
        if (hit == null || ownTeam(attacker, hit.team)) return;
        float wear = StructureFire.directHit(hit.target, caliber);
        if (wear <= 0) return;
        if (projectileId >= 0) {
            Map<Integer, Set<Long>> book = directHits(server);
            if (!book.computeIfAbsent(projectileId, k -> new HashSet<>()).add(hit.key)) return;
            DIRECT_AT.put(projectileId, directTick);
        }
        if (hit.target == Target.FOB_RADIO && attacker instanceof ServerPlayer shooter)
            MatchStatsTracker.get().recordStructureHit(server, pos, shooter);
        apply(server, hit, wear, 0F);
    }

    /** Износ {@code wear} (доля) или, для рации, готовый урон {@code radioDamage} в единицах прочности. */
    private static void apply(ServerLevel level, Hit hit, float wear, float radioDamage) {
        if (wear <= 0 && radioDamage <= 0) return;
        BlockEntity be = hit.be;
        if (be instanceof HubBlockEntity hub) {
            hub.takeDamage(level, radioDamage > 0 ? radioDamage : wear * WarfareConfig.FOB_HEALTH.get());
        } else if (be instanceof WallBlockEntity wall) {
            wall.takeFire(wear);
        } else if (be instanceof BarbedWireBlockEntity wire) {
            wire.takeFire(wear);
        } else if (be instanceof VehicleStationBlockEntity station) {
            station.takeFire(wear);
        }
    }

    private static Hit resolve(BlockEntity be) {
        if (be == null || be.isRemoved()) return null;
        if (be instanceof HubBlockEntity hub)
            return new Hit(
                    Target.FOB_RADIO, hub, hub.getTeam(), be.getBlockPos().asLong());
        if (be instanceof WallBlockEntity wall)
            return new Hit(StructureFire.wallBySize(wall.getMaxProgress()), wall, wall.getTeam(), wall.structureKey());
        if (be instanceof BarbedWireBlockEntity wire)
            return new Hit(Target.WIRE, wire, wire.getTeam(), wire.structureKey());
        // станция техники и спавн-бункер (наследник): мишень — у самой постройки
        if (be instanceof VehicleStationBlockEntity st)
            return new Hit(st.fireTarget(), st, st.getTeam(), be.getBlockPos().asLong());
        return null;
    }

    /** Постройки в радиусе взрыва: по ключу — ближайший блок постройки. */
    private static void collectNear(
            ServerLevel level, Vec3 c, double radius, Map<Long, Hit> out, Map<Long, Double> distance) {
        int minCx = SectionPos.blockToSectionCoord((int) Math.floor(c.x - radius));
        int maxCx = SectionPos.blockToSectionCoord((int) Math.floor(c.x + radius));
        int minCz = SectionPos.blockToSectionCoord((int) Math.floor(c.z - radius));
        int maxCz = SectionPos.blockToSectionCoord((int) Math.floor(c.z + radius));
        for (int cx = minCx; cx <= maxCx; cx++) {
            for (int cz = minCz; cz <= maxCz; cz++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) continue;
                for (BlockEntity be : chunk.getBlockEntities().values()) {
                    BlockPos p = be.getBlockPos();
                    double d = FobDamage.distanceToBlock(c.x, c.y, c.z, p.getX(), p.getY(), p.getZ());
                    if (d >= radius) continue;
                    Hit hit = resolve(be);
                    if (hit == null) continue;
                    Double best = distance.get(hit.key);
                    if (best == null || d < best) {
                        out.put(hit.key, hit);
                        distance.put(hit.key, d);
                    }
                }
            }
        }
    }

    private static Map<Integer, Set<Long>> directHits(ServerLevel level) {
        long now = GameClock.serverTicks(level.getServer());
        if (now != directTick) {
            directTick = now;
            DIRECT_AT.entrySet().removeIf(e -> {
                boolean old = now - e.getValue() > DIRECT_TTL;
                if (old) DIRECT.remove(e.getKey());
                return old;
            });
        }
        return DIRECT;
    }

    private static boolean ownTeam(Entity attacker, String team) {
        return attacker != null
                && attacker.getTeam() != null
                && team != null
                && attacker.getTeam().getName().equalsIgnoreCase(team);
    }

    /** Преграда осколкам считается у рации, станции и бункера; стена сама себе укрытие. */
    private static boolean shielded(Target target) {
        return target == Target.FOB_RADIO || target == Target.VEHICLE_STATION || target == Target.HAB;
    }

    /** Один луч от взрыва к постройке: попал в другой блок — взрыв за преградой. */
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
