package ru.lavafrai.uncomplicatedfpv.client.renderer;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.entity.EntityRendererProvider.Context;
import org.jetbrains.annotations.NotNull;
import ru.lavafrai.uncomplicatedfpv.client.model.DroneRelayModel;
import ru.lavafrai.uncomplicatedfpv.entity.DroneRelayEntity;
import software.bernie.geckolib.renderer.GeoEntityRenderer;
import software.bernie.geckolib.renderer.layer.AutoGlowingGeoLayer;

public final class DroneRelayRenderer extends GeoEntityRenderer<DroneRelayEntity> {
    public DroneRelayRenderer(@NotNull Context context) {
        super(context, new DroneRelayModel());
        this.shadowRadius = 0.7F;
        // маяк и индикаторы светятся в темноте (drone_relay_glowmask.png)
        addRenderLayer(new AutoGlowingGeoLayer<>(this));
    }

    @Override
    protected void applyRotations(
            @NotNull DroneRelayEntity entity,
            @NotNull PoseStack poseStack,
            float ageInTicks,
            float rotationYaw,
            float partialTick) {
        super.applyRotations(entity, poseStack, ageInTicks, rotationYaw, partialTick);
        poseStack.mulPose(Axis.YP.rotationDegrees(-entity.getYRot()));
    }
}
