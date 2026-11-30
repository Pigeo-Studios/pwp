package ru.lavafrai.uncomplicatedfpv.client.model;

import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.NotNull;
import ru.lavafrai.uncomplicatedfpv.entity.AddonDroneEntity;
import software.bernie.geckolib.model.GeoModel;

public final class AddonDroneModel<T extends AddonDroneEntity> extends GeoModel<T> {
    @NotNull
    public ResourceLocation getModelResource(@NotNull T animatable) {
        return animatable.getModelResource();
    }

    @NotNull
    public ResourceLocation getTextureResource(@NotNull T animatable) {
        return animatable.getTextureResource();
    }

    @NotNull
    public ResourceLocation getAnimationResource(@NotNull T animatable) {
        return animatable.getAnimationResource();
    }
}
