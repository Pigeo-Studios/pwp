package com.pwp.blastprotection.mixin;

import com.pwp.blastprotection.util.BlastGuard;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Воронки Explosion Overhaul не копают у мейна и в лобби ({@link BlastGuard#craterAllowedAt}): чёрный список блоков
 * ({@code ExplosionOverhaulCraterMixin}) места взрыва не знает, а входы воронки — знают. Обновил Explosion Overhaul —
 * сверь {@code CraterDeformer.apply} и {@code AsyncCraterManager.submit} (ServerLevel, Vec3, float).
 */
@Pseudo
@Mixin(
        targets = {"com.vinlanx.explosionoverhaul.CraterDeformer", "com.vinlanx.explosionoverhaul.AsyncCraterManager"},
        remap = false)
public abstract class ExplosionOverhaulCraterSiteMixin {

    @Inject(
            method = {
                "apply(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/phys/Vec3;F)V",
                "submit(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/phys/Vec3;F)V"
            },
            at = @At("HEAD"),
            cancellable = true,
            remap = false,
            require = 0)
    private static void pwp$craterSite(ServerLevel level, Vec3 pos, float power, CallbackInfo ci) {
        if (!BlastGuard.craterAllowedAt(level, pos, power)) ci.cancel();
    }
}
