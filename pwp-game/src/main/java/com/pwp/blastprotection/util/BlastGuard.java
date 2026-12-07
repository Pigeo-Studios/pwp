package com.pwp.blastprotection.util;

import com.pigeostudios.pwp.warfare.block.RallyPointBlock;
import com.pigeostudios.pwp.warfare.build.BlastRules;
import com.pigeostudios.pwp.warfare.build.BlastRules.Kind;
import com.pwp.blastprotection.config.PWPBlastConfig;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Единая проверка «сносит ли взрыв/снаряд этот блок» для всех путей сноса: калькулятор взрыва (ваниль, TaCZ, SBW —
 * {@code ExplosionDamageCalculatorMixin}, {@code EntityShouldBlockExplodeMixin}), детонация Forge ({@code BlastEvents}),
 * прямой удар снаряда SBW/DragonRise ({@code ProjectileBlockHitMixin}), воронки Explosion Overhaul
 * ({@code ExplosionOverhaulCraterMixin}). Правило — {@link BlastRules}.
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

    /** Взрыв сносит этот блок? (с учётом доли уцелевших). Конфиг не загружен (клиент) — не вмешиваемся. */
    public static boolean explosionBreaks(BlockState state) {
        if (!active()) return true;
        return !BlastRules.survivesExplosion(
                kindOf(state), survival(), ThreadLocalRandom.current().nextDouble());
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

    private static BlastRules.Survival survival() {
        return new BlastRules.Survival(
                PWPBlastConfig.SOFT_SURVIVAL.get(),
                PWPBlastConfig.HARD_SURVIVAL.get(),
                PWPBlastConfig.OTHER_SURVIVAL.get());
    }
}
