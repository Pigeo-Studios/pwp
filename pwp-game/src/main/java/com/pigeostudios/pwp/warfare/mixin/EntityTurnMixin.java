package com.pigeostudios.pwp.warfare.mixin;

import com.pigeostudios.pwp.warfare.client.FreeLookClient;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Свободный обзор: поворот мыши своего игрока при зажатой клавише крутит только камеру ({@link FreeLookClient}). */
@OnlyIn(Dist.CLIENT)
@Mixin(Entity.class)
public abstract class EntityTurnMixin {
    @Inject(method = "turn", at = @At("HEAD"), cancellable = true)
    private void pwp$freeLook(double yRot, double xRot, CallbackInfo ci) {
        if (FreeLookClient.consumeTurn((Entity) (Object) this, yRot, xRot)) ci.cancel();
    }
}
