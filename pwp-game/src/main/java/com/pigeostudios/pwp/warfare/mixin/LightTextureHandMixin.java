package com.pigeostudios.pwp.warfare.mixin;

import com.pigeostudios.pwp.warfare.client.NightDarkness;
import net.minecraft.client.renderer.LightTexture;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Руки рисуются после прохода тьмы: пока они рисуются, вместо карты света — затемнённая ({@code NightDarkness}). */
@OnlyIn(Dist.CLIENT)
@Mixin(LightTexture.class)
public abstract class LightTextureHandMixin {
    @Inject(method = "turnOnLightLayer", at = @At("RETURN"))
    private void pwp$handLightmap(CallbackInfo ci) {
        NightDarkness.onLightLayer();
    }
}
