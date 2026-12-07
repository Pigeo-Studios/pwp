package com.pwp.blastprotection.mixin;

import com.pwp.blastprotection.util.BlastGuard;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Прямой удар снаряда выбивает блок без всякого взрыва: SBW и DragonRise зовут {@code Level.destroyBlock} в попадании
 * (пушка БТР, танковый, ракета, бомбы, C4/ТМ-62 «пробивают» блок перед взрывом). Решает {@link BlastGuard}.
 * Таргеты — строками и SRG-именами (моды в проде под SRG), {@code require = 0}: обновил SBW или DragonRise — сверь
 * вызовы {@code m_46961_} в этих классах (javap) и имена методов-лямбд Kotlin.
 */
@Pseudo
@Mixin(
        targets = {
            "com.atsuishio.superbwarfare.entity.projectile.FastThrowableProjectile",
            "com.atsuishio.superbwarfare.entity.projectile.SmallCannonShellEntity",
            "com.atsuishio.superbwarfare.entity.projectile.CannonShellEntity",
            "com.atsuishio.superbwarfare.entity.projectile.MediumRocketEntity",
            "com.atsuishio.superbwarfare.entity.projectile.C4Entity",
            "com.atsuishio.superbwarfare.entity.projectile.Tm62Entity",
            "com.atsuishio.superbwarfare.entity.projectile.AerialBombEntity",
            "com.atsuishio.superbwarfare.entity.projectile.MelonBombEntity",
            "com.redabysslucia.dragonrise_reforge.entities.projectile.AAshellEntity",
            "com.redabysslucia.dragonrise_reforge.entities.projectile.AirBomb500kgEntity"
        },
        remap = false)
public abstract class ProjectileBlockHitMixin {
    private static final String LEVEL_DESTROY =
            "Lnet/minecraft/world/level/Level;m_46961_(Lnet/minecraft/core/BlockPos;Z)Z";
    private static final String SERVER_DESTROY =
            "Lnet/minecraft/server/level/ServerLevel;m_46961_(Lnet/minecraft/core/BlockPos;Z)Z";

    @Redirect(
            method = {
                "destroyBlock", // FastThrowableProjectile
                "afterHitBlock", // SmallCannonShellEntity
                "explode", // C4Entity
                "touchEntity", // Tm62Entity
                "m_8060_", // AAshellEntity.onHitBlock
                "lambda$onHitBlock$1", // AirBomb500kgEntity
                "lambda$onHitEntity$0"
            },
            at = @At(value = "INVOKE", target = LEVEL_DESTROY, remap = false),
            remap = false,
            require = 0)
    private boolean pwp$directHit(Level level, BlockPos pos, boolean drop) {
        return BlastGuard.directHitBreaks(level.getBlockState(pos)) && level.destroyBlock(pos, drop);
    }

    @Redirect(
            method = "afterHitBlock", // CannonShellEntity, MediumRocketEntity
            at = @At(value = "INVOKE", target = SERVER_DESTROY, remap = false),
            remap = false,
            require = 0)
    private boolean pwp$directHitServer(ServerLevel level, BlockPos pos, boolean drop) {
        return BlastGuard.directHitBreaks(level.getBlockState(pos)) && level.destroyBlock(pos, drop);
    }

    // Лямбды Kotlin — статические методы: обработчик тоже статический.
    @Redirect(
            method = {"afterHitEntity$lambda$0", "afterHitBlock$lambda$2"}, // AerialBombEntity
            at = @At(value = "INVOKE", target = LEVEL_DESTROY, remap = false),
            remap = false,
            require = 0)
    private static boolean pwp$directHitLambda(Level level, BlockPos pos, boolean drop) {
        return BlastGuard.directHitBreaks(level.getBlockState(pos)) && level.destroyBlock(pos, drop);
    }

    @Redirect(
            method = {"afterHitEntity$lambda$0", "afterHitBlock$lambda$2"}, // MelonBombEntity
            at = @At(value = "INVOKE", target = SERVER_DESTROY, remap = false),
            remap = false,
            require = 0)
    private static boolean pwp$directHitServerLambda(ServerLevel level, BlockPos pos, boolean drop) {
        return BlastGuard.directHitBreaks(level.getBlockState(pos)) && level.destroyBlock(pos, drop);
    }
}
