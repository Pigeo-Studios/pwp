package com.pigeostudios.pwp.warfare.mixin;

import com.mojang.blaze3d.pipeline.RenderTarget;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Копия глубины между буферами с разным форматом: TaCZ/PointBlank/SBW включают основному буферу трафарет
 * (DEPTH24_STENCIL8), а чужие буферы-копии (мягкие частицы FCP — {@code FCPParticleRenderTypes.copySceneDepth})
 * создаются без него (DEPTH_COMPONENT). glBlitFramebuffer тогда каждый кадр падает с «Depth formats do not
 * match» и спамит лог клиента, а копия остаётся пустой. Единая точка на vanilla вместо миксина в чужой мод:
 * перед копией приемник получает трафарет, если он есть у источника (Forge пересоздаёт буферы один раз).
 */
@OnlyIn(Dist.CLIENT)
@Mixin(RenderTarget.class)
public abstract class RenderTargetDepthCopyMixin {
    @Inject(method = "copyDepthFrom(Lcom/mojang/blaze3d/pipeline/RenderTarget;)V", at = @At("HEAD"))
    private void pwp$matchStencil(RenderTarget source, CallbackInfo ci) {
        RenderTarget self = (RenderTarget) (Object) this;
        if (source.isStencilEnabled() && !self.isStencilEnabled()) self.enableStencil();
    }
}
