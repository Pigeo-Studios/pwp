package com.pigeostudios.pwp.warfare.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.pigeostudios.pwp.warfare.client.ClientLayerSky;
import com.tacz.guns.client.model.bedrock.BedrockPart;
import java.util.List;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

// Лазеры насадок TaCZ — инфракрасные, как PEQ-15 в режиме IR: луч-линию видно только в опущенном ПНВ, глазом — нет
// (свет фонаря Open Lights рисуется отдельно и виден всем). В Squad видимых лазеров нет; ночью лазер — тактика
// для тех, у кого ПНВ, и не выдаёт стрелка тем, у кого его нет. В окне насадок (GUI) линия видна — там выбирают цвет.
// Обновил TaCZ — проверь имена методов BeamRenderer.renderLaserBeam*.
@OnlyIn(Dist.CLIENT)
@Pseudo
@Mixin(targets = "com.tacz.guns.client.model.functional.BeamRenderer", remap = false)
public abstract class TaczIrLaserMixin {
    private static boolean pwp$hidden(ItemDisplayContext ctx) {
        return ctx != ItemDisplayContext.GUI && !ClientLayerSky.nvgTubeDown();
    }

    @Inject(method = "renderLaserBeam", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void pwp$irBeam(
            ItemStack gun,
            PoseStack pose,
            ItemDisplayContext ctx,
            List<BedrockPart> path,
            MultiBufferSource buffers,
            CallbackInfo ci) {
        if (pwp$hidden(ctx)) ci.cancel();
    }

    @Inject(
            method = "renderLaserBeamUnaccelerated(Lnet/minecraft/world/item/ItemStack;"
                    + "Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/world/item/ItemDisplayContext;"
                    + "Ljava/util/List;Lnet/minecraft/client/renderer/MultiBufferSource;)V",
            at = @At("HEAD"),
            cancellable = true,
            remap = false,
            require = 0)
    private static void pwp$irPlain(
            ItemStack gun,
            PoseStack pose,
            ItemDisplayContext ctx,
            List<BedrockPart> path,
            MultiBufferSource buffers,
            CallbackInfo ci) {
        if (pwp$hidden(ctx)) ci.cancel();
    }

    @Inject(
            method = "renderLaserBeamUnaccelerated(Lnet/minecraft/world/item/ItemStack;"
                    + "Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/world/item/ItemDisplayContext;"
                    + "Lnet/minecraft/client/renderer/MultiBufferSource;)V",
            at = @At("HEAD"),
            cancellable = true,
            remap = false,
            require = 0)
    private static void pwp$irPlainShort(
            ItemStack gun, PoseStack pose, ItemDisplayContext ctx, MultiBufferSource buffers, CallbackInfo ci) {
        if (pwp$hidden(ctx)) ci.cancel();
    }

    // ускоренный путь: true — «нарисовано», иначе TaCZ уйдёт в обычный путь
    @Inject(
            method = "renderLaserBeamAccelerated(Lnet/minecraft/world/item/ItemStack;"
                    + "Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/world/item/ItemDisplayContext;"
                    + "Ljava/util/List;)Z",
            at = @At("HEAD"),
            cancellable = true,
            remap = false,
            require = 0)
    private static void pwp$irFast(
            ItemStack gun,
            PoseStack pose,
            ItemDisplayContext ctx,
            List<BedrockPart> path,
            CallbackInfoReturnable<Boolean> cir) {
        if (pwp$hidden(ctx)) cir.setReturnValue(true);
    }

    @Inject(
            method = "renderLaserBeamAccelerated(Lnet/minecraft/world/item/ItemStack;"
                    + "Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/world/item/ItemDisplayContext;"
                    + "Ljava/util/List;Lnet/minecraft/client/renderer/MultiBufferSource;)Z",
            at = @At("HEAD"),
            cancellable = true,
            remap = false,
            require = 0)
    private static void pwp$irFastBuf(
            ItemStack gun,
            PoseStack pose,
            ItemDisplayContext ctx,
            List<BedrockPart> path,
            MultiBufferSource buffers,
            CallbackInfoReturnable<Boolean> cir) {
        if (pwp$hidden(ctx)) cir.setReturnValue(true);
    }
}
