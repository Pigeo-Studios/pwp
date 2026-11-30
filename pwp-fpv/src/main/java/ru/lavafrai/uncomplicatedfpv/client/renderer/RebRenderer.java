package ru.lavafrai.uncomplicatedfpv.client.renderer;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.entity.EntityRendererProvider.Context;
import org.jetbrains.annotations.NotNull;
import ru.lavafrai.uncomplicatedfpv.client.model.RebModel;
import ru.lavafrai.uncomplicatedfpv.entity.RebEntity;
import software.bernie.geckolib.renderer.GeoEntityRenderer;

public final class RebRenderer extends GeoEntityRenderer<RebEntity> {
    public RebRenderer(@NotNull Context context) {
        super(context, new RebModel());
        this.shadowRadius = 0.5F;
    }

    protected void applyRotations(
            @NotNull RebEntity entity,
            @NotNull PoseStack poseStack,
            float ageInTicks,
            float rotationYaw,
            float partialTick) {
        super.applyRotations(entity, poseStack, ageInTicks, rotationYaw, partialTick);
        poseStack.mulPose(Axis.YP.rotationDegrees(-entity.getYRot()));
    }
}
