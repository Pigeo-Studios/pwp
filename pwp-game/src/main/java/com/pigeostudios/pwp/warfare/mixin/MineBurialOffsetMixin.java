package com.pigeostudios.pwp.warfare.mixin;

import com.pigeostudios.pwp.warfare.client.ClientMineBurial;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Прикопанная мина рисуется ниже своего места: только картинка, хитбокс и срабатывание не меняются. Точка —
 * ванильный {@code getRenderOffset} (рендереры мин SBW его не переопределяют).
 */
@OnlyIn(Dist.CLIENT)
@Mixin(EntityRenderer.class)
public abstract class MineBurialOffsetMixin {
    @Inject(method = "getRenderOffset", at = @At("RETURN"), cancellable = true)
    private void pwp$sinkBuriedMine(Entity entity, float partialTick, CallbackInfoReturnable<Vec3> cir) {
        float sink = ClientMineBurial.sink(entity);
        if (sink > 0F) cir.setReturnValue(cir.getReturnValue().add(0, -sink, 0));
    }
}
