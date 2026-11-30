package ru.lavafrai.uncomplicatedfpv.client.model;

import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.NotNull;
import ru.lavafrai.uncomplicatedfpv.UncomplicatedFpv;
import ru.lavafrai.uncomplicatedfpv.entity.RebMiniEntity;
import software.bernie.geckolib.model.GeoModel;

public final class RebMiniModel extends GeoModel<RebMiniEntity> {
    @NotNull
    public static final RebMiniModel.Companion Companion = new RebMiniModel.Companion();

    @NotNull
    private static final ResourceLocation MODEL = UncomplicatedFpv.Companion.id("geo/reb_mini.geo.json");

    @NotNull
    private static final ResourceLocation TEXTURE = UncomplicatedFpv.Companion.id("textures/entity/reb_mini.png");

    @NotNull
    private static final ResourceLocation ANIMATION = UncomplicatedFpv.Companion.id("animations/on_off.animation.json");

    @NotNull
    public ResourceLocation getModelResource(@NotNull RebMiniEntity animatable) {
        return MODEL;
    }

    @NotNull
    public ResourceLocation getTextureResource(@NotNull RebMiniEntity animatable) {
        return TEXTURE;
    }

    @NotNull
    public ResourceLocation getAnimationResource(@NotNull RebMiniEntity animatable) {
        return ANIMATION;
    }

    public static final class Companion {
        private Companion() {}
    }
}
