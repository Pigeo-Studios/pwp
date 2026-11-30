package ru.lavafrai.uncomplicatedfpv.client.model;

import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.NotNull;
import ru.lavafrai.uncomplicatedfpv.UncomplicatedFpv;
import ru.lavafrai.uncomplicatedfpv.entity.RebEntity;
import software.bernie.geckolib.model.GeoModel;

public final class RebModel extends GeoModel<RebEntity> {
    @NotNull
    public static final RebModel.Companion Companion = new RebModel.Companion();

    @NotNull
    private static final ResourceLocation MODEL = UncomplicatedFpv.Companion.id("geo/reb_max.geo.json");

    @NotNull
    private static final ResourceLocation TEXTURE = UncomplicatedFpv.Companion.id("textures/entity/reb_max.png");

    @NotNull
    private static final ResourceLocation ANIMATION = UncomplicatedFpv.Companion.id("animations/on_off.animation.json");

    @NotNull
    public ResourceLocation getModelResource(@NotNull RebEntity animatable) {
        return MODEL;
    }

    @NotNull
    public ResourceLocation getTextureResource(@NotNull RebEntity animatable) {
        return TEXTURE;
    }

    @NotNull
    public ResourceLocation getAnimationResource(@NotNull RebEntity animatable) {
        return ANIMATION;
    }

    public static final class Companion {
        private Companion() {}
    }
}
