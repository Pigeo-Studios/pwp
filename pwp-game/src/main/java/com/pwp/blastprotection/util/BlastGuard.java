package com.pwp.blastprotection.util;

import com.atsuishio.superbwarfare.tools.CustomExplosion;
import com.pigeostudios.pwp.warfare.block.RallyPointBlock;
import com.pigeostudios.pwp.warfare.build.BlastRules;
import com.pigeostudios.pwp.warfare.build.BlastRules.Kind;
import com.pigeostudios.pwp.warfare.build.BlockWearBook;
import com.pigeostudios.pwp.warfare.build.StructureFire.Caliber;
import com.pigeostudios.pwp.warfare.events.StructureFireEvents;
import com.pigeostudios.pwp.warfare.mixin.ExplosionAccessor;
import com.pigeostudios.pwp.warfare.server.LobbyRangeService;
import com.pigeostudios.pwp.warfare.stats.MatchStatsTracker;
import com.pigeostudios.pwp.warfare.util.DamageOwner;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.api.time.GameClock;
import com.pwp.blastprotection.config.PWPBlastConfig;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Единая проверка «сносит ли взрыв/снаряд этот блок» для всех путей сноса: калькулятор взрыва (ваниль, TaCZ, SBW —
 * {@code ExplosionDamageCalculatorMixin}, {@code EntityShouldBlockExplodeMixin}), детонация Forge ({@code BlastEvents}),
 * прямой удар снаряда SBW/DragonRise ({@code ProjectileBlockHitMixin}), воронки Explosion Overhaul
 * ({@code ExplosionOverhaulCraterMixin}). Правило — {@link BlastRules}: блоки мира в пробоине взрыва копят износ и вылетают по прочности.
 */
public final class BlastGuard {
    public static final TagKey<Block> HARD_BLAST_TAG =
            TagKey.create(Registries.BLOCK, new ResourceLocation("pwpblast", "hard_blast"));
    private static final TagKey<Block> GRAVEL_TAG =
            TagKey.create(Registries.BLOCK, new ResourceLocation("minecraft", "gravel"));
    private static final TagKey<Block> SNOW_TAG =
            TagKey.create(Registries.BLOCK, new ResourceLocation("minecraft", "snow"));
    /** Неймспейсы блоков-построек PWP. */
    private static final Set<String> STRUCTURE_NAMESPACES = Set.of("pwpwarfare", "pwp_medicine");

    private BlastGuard() {}

    /** Износ блоков по мирам. */
    private static final Map<Level, BlockWearBook> BOOKS = new WeakHashMap<>();

    /** Дальше стольких блоков от центра взрыва износ не считаем (бомба при большом «Размере пробоин»). */
    private static final int MAX_WEAR_RADIUS = 8;

    /**
     * Сносит ли сам взрыв этот блок (калькулятор взрыва: ваниль, TaCZ, SBW). Нет: блоки мира ломает только износ
     * {@link #wearAround} — лучи SBW и ванили сравнивают силу с сопротивлением блока до вопроса калькулятору, и
     * у маленьких взрывов (автопушка, АГС) до камня и кирпича вопрос не доходил. Сносит лишь ралли. Конфиг не
     * загружен (клиент) — не вмешиваемся.
     */
    public static boolean explosionBreaks(Explosion explosion, BlockPos pos, BlockState state) {
        if (!active()) return true;
        return kindOf(state) == Kind.FRAGILE_STRUCTURE;
    }

    /**
     * Износ блоков мира от взрыва ({@code ExplosionEvent.Start}): каждый блок в пробоине ({@link
     * BlastRules#breachRadius}) получает урон {@link BlastRules#blockDamage} и копит его ({@link BlockWearBook}),
     * вылетает на своей прочности, до того — трещины. Постройки PWP, жидкости и неразрушимые блоки не трогаем.
     */
    public static synchronized void wearAround(ServerLevel level, Explosion explosion) {
        if (!active() || LobbyRangeService.active()) return; // лобби взрывы не ломают (как его Detonate)
        Entity exploder = explosion.getExploder();
        Caliber caliber = exploder != null ? StructureFireEvents.caliberOf(exploder) : null;
        float radius = explosion instanceof CustomExplosion sbw
                ? sbw.getRadius()
                : ((ExplosionAccessor) explosion).pwp$radius();
        double power = BlastRules.power(caliber, radius);
        double breach = BlastRules.breachRadius(caliber, radius) * PWPBlastConfig.BREACH_SCALE.get();
        if (power <= 0 || breach <= 0) return;
        Vec3 c = explosion.getPosition();
        int r = (int) Math.ceil(Math.min(breach, MAX_WEAR_RADIUS));
        int cx = (int) Math.floor(c.x), cy = (int) Math.floor(c.y), cz = (int) Math.floor(c.z);
        List<WarfareWorldData.MainProtectionZone> mains = mainsNear(level, c, r + 1);
        BlockWearBook book = BOOKS.computeIfAbsent(level, l -> new BlockWearBook());
        long now = GameClock.serverTicks(level.getServer());
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        // ралли в пробоине любого фугаса сносится (калькулятор взрыва до него у малых взрывов не доходит); очки —
        // взорвавшему
        DamageSource source = ((ExplosionAccessor) explosion).pwp$damageSource();
        ServerPlayer[] culprit = {null};
        Consumer<BlockPos> rally = pos -> {
            if (culprit[0] == null && source != null) culprit[0] = DamageOwner.of(source, level.getServer());
            if (culprit[0] != null) MatchStatsTracker.get().recordStructureHit(level, pos, culprit[0]);
            level.destroyBlock(pos, false);
        };
        for (int x = cx - r; x <= cx + r; x++) {
            for (int y = cy - r; y <= cy + r; y++) {
                for (int z = cz - r; z <= cz + r; z++) {
                    double dx = x + 0.5 - c.x, dy = y + 0.5 - c.y, dz = z + 0.5 - c.z;
                    double damage = BlastRules.blockDamage(power, Math.sqrt(dx * dx + dy * dy + dz * dz), breach);
                    if (damage > 0) wear(level, book, mains, m.set(x, y, z), damage, now, rally);
                }
            }
        }
    }

    /**
     * Износ блока от прямого попадания без взрыва ({@link BlastRules#directWear}: крупнокалиберный пулемёт,
     * бронебойный автопушки) — по тем же правилам, что и взрыв. Масштаб — тот же «Размер пробоин».
     */
    public static synchronized void directWear(ServerLevel level, BlockPos pos, Caliber caliber) {
        if (!active() || LobbyRangeService.active()) return;
        double damage = BlastRules.directWear(caliber) * PWPBlastConfig.BREACH_SCALE.get();
        if (damage <= 0) return;
        List<WarfareWorldData.MainProtectionZone> mains = mainsNear(level, Vec3.atCenterOf(pos), 1);
        BlockWearBook book = BOOKS.computeIfAbsent(level, l -> new BlockWearBook());
        wear(level, book, mains, pos.mutable(), damage, GameClock.serverTicks(level.getServer()), null);
    }

    /**
     * Один блок получает износ: вылетел — сносим, нет — трещины. Мейн, жидкости, постройки PWP не трогаем; ралли —
     * в {@code rally} (взрыв его сносит, прямое попадание — нет: {@code null}).
     */
    private static void wear(
            ServerLevel level,
            BlockWearBook book,
            List<WarfareWorldData.MainProtectionZone> mains,
            BlockPos.MutableBlockPos m,
            double damage,
            long now,
            Consumer<BlockPos> rally) {
        if (!level.isLoaded(m) || inMain(mains, m)) return;
        BlockState state = level.getBlockState(m);
        if (state.isAir() || !state.getFluidState().isEmpty()) return;
        Kind kind = kindOf(state);
        if (kind == Kind.FRAGILE_STRUCTURE && rally != null) rally.accept(m.immutable());
        if (kind == Kind.STRUCTURE || kind == Kind.FRAGILE_STRUCTURE) return;
        BlockWearBook.Hit hit = book.hit(
                m.asLong(),
                damage,
                BlastRules.blastHardness(state.getDestroySpeed(level, m), isWood(state, level, m)),
                now,
                ThreadLocalRandom.current()::nextDouble);
        BlockPos pos = m.immutable();
        if (hit.broken()) {
            level.destroyBlockProgress(crackId(pos), pos, -1);
            level.destroyBlock(pos, false);
        } else if (hit.crackStage() > 0) {
            level.destroyBlockProgress(crackId(pos), pos, hit.crackStage());
        }
    }

    /** Мейн-зоны, задевающие куб вокруг точки (как {@code PlayerItemEvents.onExplosionDetonate} — мейн взрыв не трогает). */
    private static List<WarfareWorldData.MainProtectionZone> mainsNear(ServerLevel level, Vec3 c, double reach) {
        List<WarfareWorldData.MainProtectionZone> mains = new ArrayList<>();
        AABB box = new AABB(c, c).inflate(reach);
        for (var zone : WarfareWorldData.get(level).structures.mainZones)
            if (zone.area.intersects(box)) mains.add(zone);
        return mains;
    }

    /**
     * Воронка Explosion Overhaul здесь можно? Нет — в лобби и у мейна (мод копает сам, мимо {@code ExplosionEvent}).
     * Зовут {@code ExplosionOverhaulCraterSiteMixin} на входах {@code CraterDeformer.apply}/{@code AsyncCraterManager.submit}.
     */
    public static boolean craterAllowedAt(ServerLevel level, Vec3 center, float power) {
        if (!active()) return true;
        if (LobbyRangeService.active()) return false;
        return mainsNear(level, center, Math.max(4, power * 1.5) + 2).isEmpty();
    }

    /** Деревянный блок — по звуку (ловит и мебель/доски модов карт). */
    private static boolean isWood(BlockState state, ServerLevel level, BlockPos pos) {
        SoundType s = state.getSoundType(level, pos, null);
        return s == SoundType.WOOD
                || s == SoundType.BAMBOO_WOOD
                || s == SoundType.CHERRY_WOOD
                || s == SoundType.NETHER_WOOD
                || state.is(BlockTags.PLANKS)
                || state.is(BlockTags.LOGS);
    }

    private static boolean inMain(List<WarfareWorldData.MainProtectionZone> mains, BlockPos pos) {
        if (mains.isEmpty()) return false;
        Vec3 p = Vec3.atCenterOf(pos);
        for (var zone : mains) if (zone.isInside(p)) return true;
        return false;
    }

    /** Свой «ломающий» на каждый блок (отрицательный — не совпадёт с id сущности): трещины разных блоков не мешают. */
    private static int crackId(BlockPos pos) {
        return Integer.MIN_VALUE | (Long.hashCode(pos.asLong()) & 0x3FFFFFFF);
    }

    /** Блок воронки Explosion Overhaul (спрашивает без места; место — {@link #craterAllowedAt}): только грунт, постройки — никогда. */
    public static boolean craterBreaks(BlockState state) {
        if (!active()) return true;
        return BlastRules.craterBreaks(kindOf(state), PWPBlastConfig.GROUND_CRATERS.get());
    }

    /** Постройка PWP, которую взрыв не сносит никогда (без случайности — для детонации Forge). */
    public static boolean isImmuneStructure(BlockState state) {
        return active() && kindOf(state) == Kind.STRUCTURE;
    }

    /** Прямое попадание снаряда (без взрыва) выбивает этот блок? */
    public static boolean directHitBreaks(BlockState state) {
        if (!active()) return true;
        return BlastRules.directHitBreaks(kindOf(state), PWPBlastConfig.DIRECT_HITS_BREAK_BLOCKS.get());
    }

    public static Kind kindOf(BlockState state) {
        Block block = state.getBlock();
        if (block instanceof RallyPointBlock) return Kind.FRAGILE_STRUCTURE;
        if (PWPBlastConfig.STRUCTURES_IMMUNE.get()) {
            ResourceLocation id = BuiltInRegistries.BLOCK.getKey(block);
            if (STRUCTURE_NAMESPACES.contains(id.getNamespace())) return Kind.STRUCTURE;
        }
        if (state.is(BlockTags.BASE_STONE_OVERWORLD)
                || state.is(BlockTags.LOGS)
                || state.is(BlockTags.PLANKS)
                || state.is(BlockTags.TERRACOTTA)
                || state.is(BlockTags.ICE)
                || state.is(HARD_BLAST_TAG)) {
            return Kind.HARD;
        }
        if (state.is(BlockTags.DIRT) || state.is(BlockTags.SAND) || state.is(GRAVEL_TAG) || state.is(SNOW_TAG)) {
            return Kind.SOFT;
        }
        return Kind.OTHER;
    }

    private static boolean active() {
        return PWPBlastConfig.SPEC.isLoaded() && PWPBlastConfig.ENABLED.get();
    }
}
