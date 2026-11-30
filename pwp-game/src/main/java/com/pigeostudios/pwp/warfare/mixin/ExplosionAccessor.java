package com.pigeostudios.pwp.warfare.mixin;

import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.level.Explosion;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Радиус и источник взрыва — урон по радио ФОБа ({@code FobDamageEvents}). */
@Mixin(Explosion.class)
public interface ExplosionAccessor {
    @Accessor("radius")
    float pwp$radius();

    @Accessor("damageSource")
    DamageSource pwp$damageSource();
}
