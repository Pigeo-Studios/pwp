package com.pwp.cosmetics.client.support;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Крылья «Гвардии» ({@code SupportPerks}, {@code docs/SUPPORT.md}): выдавленная из картинки сетка ({@link WingMesh}) на
 * спине, поза — пружина {@code SupportPerks.Wing} из {@link SupportFxClient}. Раскрытие — поворот в плоскости спины
 * (сложены — кончики вниз вдоль спины, раскрыты — в стороны и чуть вверх), взмах и стреловидность — поворот вокруг
 * вертикали через сустав. Крылья идут за корпусом (присед наклоняет их вместе со спиной).
 */
@OnlyIn(Dist.CLIENT)
final class SupportWingsLayer extends RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> {
    /** Картинка крыльев старшей ступени (генерация по листу, {@code docs/SUPPORT.md}). */
    static final ResourceLocation TEXTURE = new ResourceLocation("pwp_cosmetics", "textures/support/wings_3.png");

    /** Отвод назад в покое (градусы): крылья не лежат в спине. */
    private static final float SWEEP = 16F;

    SupportWingsLayer(RenderLayerParent<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> parent) {
        super(parent);
    }

    @Override
    public void render(
            PoseStack pose,
            MultiBufferSource buffers,
            int light,
            AbstractClientPlayer player,
            float limbSwing,
            float limbSwingAmount,
            float partial,
            float ageInTicks,
            float netHeadYaw,
            float headPitch) {
        if (player.isInvisible() || player.isSpectator() || player.isPassenger()) return;
        // у основателя свои крылья (FounderLayer) — две пары друг на друге не рисуем
        if (com.pwp.cosmetics.client.founder.FounderFxClient.active(player)) return;
        com.pwp.api.cosmetics.SupportPerks.Wing wing = SupportFxClient.wing(player);
        if (wing == null) return;
        WingMesh mesh = WingMesh.get(TEXTURE);
        if (mesh == null) return;
        VertexConsumer vc = buffers.getBuffer(RenderType.entityCutoutNoCull(TEXTURE));
        float spread = wing.spread(partial);
        float flap = wing.flap(partial);
        // в плоскости спины: 90° раскрытия — кончики в стороны (0° поворота), 0° — вниз; раскрытые чуть вверх
        float inPlane = (90F - spread) - 14F * (spread / 90F);
        pose.pushPose();
        getParentModel().body.translateAndRotate(pose);
        pose.translate(0F, 0.2F, 0.17F); // лопатки, чуть за спиной
        for (int side = 1; side >= -1; side -= 2) {
            pose.pushPose();
            pose.scale(side, 1F, 1F);
            pose.translate(0.05F, 0F, 0F);
            pose.mulPose(Axis.YP.rotationDegrees(-(SWEEP + flap)));
            pose.mulPose(Axis.ZP.rotationDegrees(inPlane));
            mesh.render(pose, vc, light);
            pose.popPose();
        }
        pose.popPose();
    }
}
