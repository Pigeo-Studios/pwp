package com.pwp.blastprotection.mixin;

import com.pwp.blastprotection.util.BlastGuard;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Воронки Explosion Overhaul (ванильные взрывы и TaCZ) копают блоки сами, мимо калькулятора взрыва; спрашивают только
 * свой чёрный список. Воронка копает только грунт ({@link BlastGuard#craterBreaks}): дом и камень для неё — «в чёрном списке». Обновил Explosion
 * Overhaul — сверь {@code ExplosionOverhaul.isBlockBlacklisted/isBlockStateBlacklisted} (зовут CraterDeformer и
 * AsyncCraterManager).
 */
@Pseudo
@Mixin(targets = "com.vinlanx.explosionoverhaul.ExplosionOverhaul", remap = false)
public abstract class ExplosionOverhaulCraterMixin {

    @Inject(
            method = "isBlockBlacklisted(Lnet/minecraft/world/level/block/Block;)Z",
            at = @At("HEAD"),
            cancellable = true,
            remap = false,
            require = 0)
    private static void pwp$spareBlock(Block block, CallbackInfoReturnable<Boolean> cir) {
        if (!BlastGuard.craterBreaks(block.defaultBlockState())) cir.setReturnValue(true);
    }

    @Inject(
            method = "isBlockStateBlacklisted(Lnet/minecraft/world/level/block/state/BlockState;)Z",
            at = @At("HEAD"),
            cancellable = true,
            remap = false,
            require = 0)
    private static void pwp$spareState(BlockState state, CallbackInfoReturnable<Boolean> cir) {
        if (!BlastGuard.craterBreaks(state)) cir.setReturnValue(true);
    }
}
