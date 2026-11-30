package ru.lavafrai.uncomplicatedfpv.client.renderer;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRendererProvider.Context;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.NotNull;
import ru.lavafrai.uncomplicatedfpv.client.model.Shahed136Model;
import ru.lavafrai.uncomplicatedfpv.entity.Shahed136Entity;
import software.bernie.geckolib.renderer.GeoEntityRenderer;

public final class Shahed136Renderer extends GeoEntityRenderer<Shahed136Entity> {
    public Shahed136Renderer(@NotNull Context context) {
        super(context, new Shahed136Model());
        this.shadowRadius = 1.5F;
    }

    public void render(
            @NotNull Shahed136Entity entity,
            float entityYaw,
            float partialTick,
            @NotNull PoseStack poseStack,
            @NotNull MultiBufferSource bufferSource,
            int packedLight) {
        poseStack.pushPose();
        float yaw = Mth.lerp(partialTick, entity.yRotO, entity.getYRot());
        float pitch = Mth.lerp(partialTick, entity.xRotO, entity.getXRot());
        float roll = entity.getRoll(partialTick);
        poseStack.mulPose(Axis.YP.rotationDegrees(-yaw));
        poseStack.mulPose(Axis.XP.rotationDegrees(pitch));
        poseStack.mulPose(Axis.ZP.rotationDegrees(roll));
        super.render(entity, entityYaw, partialTick, poseStack, bufferSource, packedLight);
        poseStack.popPose();
    }
}
