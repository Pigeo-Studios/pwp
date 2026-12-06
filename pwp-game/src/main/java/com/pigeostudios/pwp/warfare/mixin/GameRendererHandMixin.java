package com.pigeostudios.pwp.warfare.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.pigeostudios.pwp.warfare.client.NightDarkness;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Отрезок кадра «рисуются руки» — для затемнённой карты света ({@code NightDarkness}). */
@OnlyIn(Dist.CLIENT)
@Mixin(GameRenderer.class)
public abstract class GameRendererHandMixin {
    @Inject(method = "renderItemInHand", at = @At("HEAD"))
    private void pwp$handBegin(PoseStack pose, Camera camera, float partialTick, CallbackInfo ci) {
        NightDarkness.handBegin();
    }

    @Inject(method = "renderItemInHand", at = @At("RETURN"))
    private void pwp$handEnd(PoseStack pose, Camera camera, float partialTick, CallbackInfo ci) {
        NightDarkness.handEnd();
    }
}
