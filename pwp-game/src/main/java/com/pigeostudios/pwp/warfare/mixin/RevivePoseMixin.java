package com.pigeostudios.pwp.warfare.mixin;

import com.pigeostudios.pwp.warfare.client.RevivePose;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Поза поднимающего раненого поверх ванильной анимации игрока ({@link RevivePose}). */
@OnlyIn(Dist.CLIENT)
@Mixin(PlayerModel.class)
public class RevivePoseMixin<T extends LivingEntity> {
    @Inject(method = "setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V", at = @At("TAIL"))
    private void pwpwarfare$revivePose(
            T entity,
            float limbSwing,
            float limbSwingAmount,
            float ageInTicks,
            float netHeadYaw,
            float headPitch,
            CallbackInfo ci) {
        RevivePose.apply((PlayerModel<?>) (Object) this, entity, ageInTicks);
    }
}
