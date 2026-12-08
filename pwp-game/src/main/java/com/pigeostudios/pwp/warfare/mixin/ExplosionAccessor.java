package com.pigeostudios.pwp.warfare.mixin;

import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Радиус, источник и мир взрыва — огонь по постройкам ({@code StructureFireEvents}) и износ блоков ({@code BlastGuard}). */
@Mixin(Explosion.class)
public interface ExplosionAccessor {
    @Accessor("radius")
    float pwp$radius();

    @Accessor("damageSource")
    DamageSource pwp$damageSource();

    /** Мир взрыва — трещины износа блоков ({@code BlastGuard}). */
    @Accessor("level")
    Level pwp$level();
}
