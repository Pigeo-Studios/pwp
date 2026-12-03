package com.pigeostudios.pwp.warfare.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.pigeostudios.pwp.warfare.client.GunFinishTextures;
import com.tacz.guns.client.renderer.item.GunItemRendererWrapper;
import com.tacz.guns.client.resource.GunDisplayInstance;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Отделки стволов (кейсы): TaCZ 1.2.0 берёт текстуру ствола {@code GunDisplayInstance.getModelTexture()} в двух местах —
 * от первого лица ({@code lambda$renderFirstPerson$5}) и всё остальное: другие игроки, земля, GUI
 * ({@code lambda$renderByItem$6}). В обоих есть стек ствола — по его {@code PwpFinish} подставляем перекрашенную
 * текстуру ({@link GunFinishTextures}). {@code require = 0}: обновился TaCZ и лямбды переименованы — отделок нет, игра
 * работает (проверить после обновления TaCZ, AGENTS.md).
 */
@OnlyIn(Dist.CLIENT)
@Mixin(value = GunItemRendererWrapper.class, remap = false)
public abstract class TaczGunFinishMixin {
    @Redirect(
            method =
                    "lambda$renderByItem$6(Lnet/minecraft/world/item/ItemDisplayContext;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;IILnet/minecraft/world/item/ItemStack;Lcom/tacz/guns/client/resource/GunDisplayInstance;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lcom/tacz/guns/client/resource/GunDisplayInstance;getModelTexture()Lnet/minecraft/resources/ResourceLocation;"),
            require = 0)
    private static ResourceLocation pwp$finishWorld(
            GunDisplayInstance self,
            ItemDisplayContext ctx,
            PoseStack pose,
            MultiBufferSource buffer,
            int light,
            int overlay,
            ItemStack stack,
            GunDisplayInstance display) {
        return GunFinishTextures.neutralFor(stack, self.getGunModel(), self.getModelTexture());
    }

    @Redirect(
            method =
                    "lambda$renderFirstPerson$5(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/client/player/LocalPlayer;FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/world/item/ItemDisplayContext;ILnet/minecraft/client/renderer/MultiBufferSource;Lcom/tacz/guns/client/resource/GunDisplayInstance;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lcom/tacz/guns/client/resource/GunDisplayInstance;getModelTexture()Lnet/minecraft/resources/ResourceLocation;"),
            require = 0)
    private ResourceLocation pwp$finishFirstPerson(
            GunDisplayInstance self,
            ItemStack stack,
            LocalPlayer player,
            float partialTick,
            PoseStack pose,
            ItemDisplayContext ctx,
            int light,
            MultiBufferSource buffer,
            GunDisplayInstance display) {
        return GunFinishTextures.neutralFor(stack, self.getGunModel(), self.getModelTexture());
    }
    /**
     * Вне первого лица (рамка, стойка, другие игроки, земля) TaCZ сначала рисует ствол готовым VBO-мешем
     * ({@code ExternalGunItemVboRenderer}) и до модели с текстурой не доходит. Ствол с отделкой пускаем обычным путём —
     * через модель, где кубики красит {@code TaczCubeTintMixin}; без отделки — как было.
     */
    @Redirect(
            method =
                    "lambda$renderByItem$6(Lnet/minecraft/world/item/ItemDisplayContext;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;IILnet/minecraft/world/item/ItemStack;Lcom/tacz/guns/client/resource/GunDisplayInstance;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lcom/tacz/guns/client/renderer/item/ExternalGunItemVboRenderer;tryRender(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemDisplayContext;ZLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;II)Lcom/tacz/guns/client/renderer/item/StaticGunRenderResult;"),
            require = 0)
    private static com.tacz.guns.client.renderer.item.StaticGunRenderResult pwp$skipVboForFinish(
            ItemStack stack,
            ItemDisplayContext ctx,
            boolean lod,
            PoseStack pose,
            MultiBufferSource buffer,
            int light,
            int overlay) {
        if (stack != null
                && stack.hasTag()
                && com.pwp.api.cosmetics.GunFinish.of(stack.getTag().getString(com.pwp.api.cosmetics.GunFinish.TAG))
                        != null) {
            return com.tacz.guns.client.renderer.item.StaticGunRenderResult.UNSUPPORTED;
        }
        return com.tacz.guns.client.renderer.item.ExternalGunItemVboRenderer.tryRender(
                stack, ctx, lod, pose, buffer, light, overlay);
    }

    /** Иконка ствола в инвентаре и хотбаре — 2D-текстура слота, её тоже перекрашиваем. */
    @Redirect(
            method =
                    "lambda$renderByItem$6(Lnet/minecraft/world/item/ItemDisplayContext;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;IILnet/minecraft/world/item/ItemStack;Lcom/tacz/guns/client/resource/GunDisplayInstance;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lcom/tacz/guns/client/resource/GunDisplayInstance;getSlotTexture()Lnet/minecraft/resources/ResourceLocation;"),
            require = 0)
    private static ResourceLocation pwp$finishSlot(
            GunDisplayInstance self,
            ItemDisplayContext ctx,
            PoseStack pose,
            MultiBufferSource buffer,
            int light,
            int overlay,
            ItemStack stack,
            GunDisplayInstance display) {
        return GunFinishTextures.forStack(stack, self.getSlotTexture());
    }

    /** Упрощённая модель (LOD — ствол на земле и вдали): её текстура — правая часть пары (модель, текстура). */
    @Redirect(
            method =
                    "lambda$renderByItem$6(Lnet/minecraft/world/item/ItemDisplayContext;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;IILnet/minecraft/world/item/ItemStack;Lcom/tacz/guns/client/resource/GunDisplayInstance;)V",
            at = @At(value = "INVOKE", target = "Lorg/apache/commons/lang3/tuple/Pair;getRight()Ljava/lang/Object;"),
            require = 0)
    private static Object pwp$finishLod(
            org.apache.commons.lang3.tuple.Pair<?, ?> pair,
            ItemDisplayContext ctx,
            PoseStack pose,
            MultiBufferSource buffer,
            int light,
            int overlay,
            ItemStack stack,
            GunDisplayInstance display) {
        Object right = pair.getRight();
        if (!(right instanceof ResourceLocation rl)) return right;
        // LOD — безымянные кости: материал берётся у полной модели того же ствола
        return GunFinishTextures.neutralFor(
                stack,
                pair.getLeft(),
                rl,
                display == null ? null : display.getGunModel(),
                display == null ? null : display.getModelTexture());
    }
    /** Ствол дорисован — кубики других моделей TaCZ больше не красим. */
    @org.spongepowered.asm.mixin.injection.Inject(
            method =
                    "lambda$renderByItem$6(Lnet/minecraft/world/item/ItemDisplayContext;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;IILnet/minecraft/world/item/ItemStack;Lcom/tacz/guns/client/resource/GunDisplayInstance;)V",
            at = @At("RETURN"),
            require = 0)
    private static void pwp$endWorld(
            ItemDisplayContext ctx,
            PoseStack pose,
            MultiBufferSource buffer,
            int light,
            int overlay,
            ItemStack stack,
            GunDisplayInstance display,
            org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        com.pigeostudios.pwp.warfare.client.GunFinishRender.end();
    }

    @org.spongepowered.asm.mixin.injection.Inject(
            method =
                    "lambda$renderFirstPerson$5(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/client/player/LocalPlayer;FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/world/item/ItemDisplayContext;ILnet/minecraft/client/renderer/MultiBufferSource;Lcom/tacz/guns/client/resource/GunDisplayInstance;)V",
            at = @At("RETURN"),
            require = 0)
    private void pwp$endFirstPerson(
            ItemStack stack,
            LocalPlayer player,
            float partialTick,
            PoseStack pose,
            ItemDisplayContext ctx,
            int light,
            MultiBufferSource buffer,
            GunDisplayInstance display,
            org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        com.pigeostudios.pwp.warfare.client.GunFinishRender.end();
    }
}
