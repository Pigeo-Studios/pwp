package ru.lavafrai.uncomplicatedfpv.client.model;

import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.NotNull;
import ru.lavafrai.uncomplicatedfpv.UncomplicatedFpv;
import ru.lavafrai.uncomplicatedfpv.entity.Shahed136Entity;
import software.bernie.geckolib.model.GeoModel;

public final class Shahed136Model extends GeoModel<Shahed136Entity> {
    @NotNull
    public static final Shahed136Model.Companion Companion = new Shahed136Model.Companion();

    @NotNull
    private static final ResourceLocation MODEL = UncomplicatedFpv.Companion.id("geo/shahed136.geo.json");

    @NotNull
    private static final ResourceLocation TEXTURE = UncomplicatedFpv.Companion.id("textures/entity/shahed136.png");

    @NotNull
    private static final ResourceLocation ANIMATION =
            UncomplicatedFpv.Companion.id("animations/shahed136.animation.json");

    @NotNull
    public ResourceLocation getModelResource(@NotNull Shahed136Entity animatable) {
        return MODEL;
    }

    @NotNull
    public ResourceLocation getTextureResource(@NotNull Shahed136Entity animatable) {
        return TEXTURE;
    }

    @NotNull
    public ResourceLocation getAnimationResource(@NotNull Shahed136Entity animatable) {
        return ANIMATION;
    }

    public static final class Companion {
        private Companion() {}
    }
}
