package com.pwp.cosmetics.client.founder;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.EntityModelSet;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Items;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

/**
 * Слой игрока для основателя: драконьи крылья (кости, перепонка и светящиеся прожилки, {@link DemonWingsModel}) и
 * шипастый нимб за головой, который вращается и следует за взглядом. Видно со стороны (другим и самому по F5);
 * пропадает в невидимости, у наблюдателя, в технике (крылья) и с надетой элитрой.
 */
@OnlyIn(Dist.CLIENT)
public final class FounderLayer extends RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> {
    public static final ModelLayerLocation WINGS_LAYER =
            new ModelLayerLocation(new ResourceLocation("pwp_cosmetics", "demon_wings"), "main");

    private static final ResourceLocation BONES = tex("demon_wings");
    private static final ResourceLocation SKIN = tex("demon_wings_2");
    private static final ResourceLocation GLOW = tex("demon_wings_glow");
    private static final ResourceLocation HALO = tex("demon_halo");

    private final DemonWingsModel wings;

    public FounderLayer(
            RenderLayerParent<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> parent, EntityModelSet models) {
        super(parent);
        this.wings = new DemonWingsModel(models.bakeLayer(WINGS_LAYER));
    }

    private static ResourceLocation tex(String name) {
        return new ResourceLocation("pwp_cosmetics", "textures/founder/" + name + ".png");
    }

    @Override
    public void render(
            PoseStack pose,
            MultiBufferSource buf,
            int light,
            AbstractClientPlayer player,
            float limbSwing,
            float limbSwingAmount,
            float partial,
            float ageInTicks,
            float netHeadYaw,
            float headPitch) {
        if (!FounderFxClient.active(player)) return;
        float pulse = FounderFxClient.pulse(player, partial);
        boolean elytra = player.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA);
        if (!elytra && !player.isPassenger()) {
            pose.pushPose();
            pose.translate(0D, 0D, 0.125D);
            wings.pose(FounderFxClient.pose(player, partial));
            int overlay = OverlayTexture.NO_OVERLAY;
            wings.render(pose, buf.getBuffer(RenderType.entityTranslucent(BONES)), light, overlay, 1F, 1F, 1F, 1F);
            wings.render(pose, buf.getBuffer(RenderType.entityTranslucent(SKIN)), light, overlay, 1F, 1F, 1F, 1F);
            wings.render(
                    pose,
                    buf.getBuffer(RenderType.eyes(GLOW)),
                    LightTexture.FULL_BRIGHT,
                    overlay,
                    pulse,
                    pulse,
                    pulse,
                    1F);
            pose.popPose();
        }
        // нимб: в пространстве головы, за затылком, вращается в своей плоскости
        pose.pushPose();
        getParentModel().head.translateAndRotate(pose);
        pose.translate(0D, -0.34D + Mth.sin((player.tickCount + partial) * 0.08F) * 0.02D, 0.33D);
        pose.mulPose(Axis.ZP.rotationDegrees((player.tickCount + partial) * 1.6F));
        haloQuad(pose, buf, 0.42F, pulse);
        pose.popPose();
    }

    /** Нимб — квадрат на плоскости XY (лицом вперёд/назад), обе стороны, аддитивно и без света. */
    private static void haloQuad(PoseStack pose, MultiBufferSource buf, float half, float glow) {
        VertexConsumer vc = buf.getBuffer(RenderType.eyes(HALO));
        Matrix4f m = pose.last().pose();
        Matrix3f n = pose.last().normal();
        int c = Mth.clamp(Math.round(glow * 255), 0, 255);
        float[][] pts = {{-half, -half, 0, 0}, {-half, half, 0, 1}, {half, half, 1, 1}, {half, -half, 1, 0}};
        for (int i = 0; i < 4; i++) FounderFxClient.vertex(vc, m, n, pts[i][0], pts[i][1], 0, pts[i][2], pts[i][3], c);
        for (int i = 3; i >= 0; i--) FounderFxClient.vertex(vc, m, n, pts[i][0], pts[i][1], 0, pts[i][2], pts[i][3], c);
    }
}
