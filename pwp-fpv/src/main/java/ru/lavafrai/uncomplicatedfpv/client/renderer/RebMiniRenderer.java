package ru.lavafrai.uncomplicatedfpv.client.renderer;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.entity.EntityRendererProvider.Context;
import org.jetbrains.annotations.NotNull;
import ru.lavafrai.uncomplicatedfpv.client.model.RebMiniModel;
import ru.lavafrai.uncomplicatedfpv.entity.RebMiniEntity;
import software.bernie.geckolib.renderer.GeoEntityRenderer;

public final class RebMiniRenderer extends GeoEntityRenderer<RebMiniEntity> {
    public RebMiniRenderer(@NotNull Context context) {
        super(context, new RebMiniModel());
        this.shadowRadius = 0.3F;
    }

    protected void applyRotations(
            @NotNull RebMiniEntity entity,
            @NotNull PoseStack poseStack,
            float ageInTicks,
            float rotationYaw,
            float partialTick) {
        super.applyRotations(entity, poseStack, ageInTicks, rotationYaw, partialTick);
        poseStack.mulPose(Axis.YP.rotationDegrees(-entity.getYRot()));
    }
}
