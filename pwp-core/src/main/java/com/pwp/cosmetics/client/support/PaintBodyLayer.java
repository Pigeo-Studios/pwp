package com.pwp.cosmetics.client.support;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.pwp.api.cosmetics.Paintball;
import java.util.List;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.joml.Vector3f;

/**
 * Кляксы пейнтбола на игроке ({@link PaintballClient}, место — {@link Paintball#onBody}): наклейка на грань части
 * модели чуть над вторым слоем скина — идёт за анимацией (руки, ноги, голова), бледнеет к концу жизни.
 */
@OnlyIn(Dist.CLIENT)
final class PaintBodyLayer extends RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> {
    /** Над вторым слоем скина: куртка и рукава раздуты на 0.25 px, шапка — на 0.5. */
    private static final float LIFT = 0.32F;

    private static final float LIFT_HEAD = 0.58F;

    PaintBodyLayer(RenderLayerParent<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> parent) {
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
        if (player.isInvisible() || player.isSpectator()) return;
        List<PaintballClient.BodySplat> list = PaintballClient.body(player.getId());
        if (list.isEmpty()) return;
        VertexConsumer vc = buffers.getBuffer(RenderType.entityTranslucent(PaintballClient.SHEET));
        long now = System.currentTimeMillis();
        PlayerModel<AbstractClientPlayer> model = getParentModel();
        int i = 0;
        for (PaintballClient.BodySplat s : list) {
            i++;
            float a = Paintball.alpha(s.born(), Paintball.BODY_LIFE_MS, now);
            if (a <= 0) continue;
            Paintball.BodySplat at = s.at();
            ModelPart part =
                    switch (at.part()) {
                        case HEAD -> model.head;
                        case BODY -> model.body;
                        case RIGHT_ARM -> model.rightArm;
                        case LEFT_ARM -> model.leftArm;
                        case RIGHT_LEG -> model.rightLeg;
                        case LEFT_LEG -> model.leftLeg;
                    };
            if (!part.visible) continue;
            pose.pushPose();
            part.translateAndRotate(pose);
            pose.scale(1F / 16F, 1F / 16F, 1F / 16F);
            float lift = (at.part() == Paintball.Part.HEAD ? LIFT_HEAD : LIFT) + 0.01F * (i % 6);
            int axis = at.axis();
            int ua = axis == 0 ? 1 : 0, va = axis == 2 ? 1 : 2;
            float[] o = new float[3];
            o[axis] = (float) (at.plane() + at.sign() * lift);
            Vector3f nrm = new Vector3f();
            nrm.setComponent(axis, at.sign());
            Vector3f au = new Vector3f(), av = new Vector3f();
            au.setComponent(ua, 1);
            av.setComponent(va, 1);
            PaintballClient.quad(
                    vc,
                    pose.last().pose(),
                    pose.last().normal(),
                    o[0],
                    o[1],
                    o[2],
                    au,
                    av,
                    at.u(),
                    at.v(),
                    (float) at.size() / 2F,
                    s.rot(),
                    s.variant(),
                    s.color(),
                    a,
                    light,
                    nrm);
            pose.popPose();
        }
    }
}
