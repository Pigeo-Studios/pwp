package com.pigeostudios.pwp.warfare.mixin;

import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Ключ здоровья в метаданных сущности — маска HP врага ({@code EnemyHealthMask}). */
@Mixin(LivingEntity.class)
public interface LivingEntityHealthAccessor {
    @Accessor("DATA_HEALTH_ID")
    static EntityDataAccessor<Float> pwp$healthId() {
        throw new AssertionError();
    }
}
