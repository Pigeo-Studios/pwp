package com.pigeostudios.pwp.warfare.mixin;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.renderer.LightTexture;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Пиксели карты света кадра — доли тьмы ночного слоя ({@code NightDarkness}). */
@OnlyIn(Dist.CLIENT)
@Mixin(LightTexture.class)
public interface LightTextureAccessor {
    @Accessor("lightPixels")
    NativeImage pwp$lightPixels();
}
