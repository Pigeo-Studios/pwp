package ru.lavafrai.uncomplicatedfpv.client.model;

import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.NotNull;
import ru.lavafrai.uncomplicatedfpv.UncomplicatedFpv;
import ru.lavafrai.uncomplicatedfpv.entity.DroneRelayEntity;
import software.bernie.geckolib.model.GeoModel;

/** Модель ретранслятора (PWP): генерируется {@code tools/generate_drone_relay_model.py}. */
public final class DroneRelayModel extends GeoModel<DroneRelayEntity> {
    private static final ResourceLocation MODEL = UncomplicatedFpv.Companion.id("geo/drone_relay.geo.json");
    private static final ResourceLocation TEXTURE = UncomplicatedFpv.Companion.id("textures/entity/drone_relay.png");
    private static final ResourceLocation ANIMATION =
            UncomplicatedFpv.Companion.id("animations/drone_relay.animation.json");

    @NotNull
    @Override
    public ResourceLocation getModelResource(@NotNull DroneRelayEntity animatable) {
        return MODEL;
    }

    @NotNull
    @Override
    public ResourceLocation getTextureResource(@NotNull DroneRelayEntity animatable) {
        return TEXTURE;
    }

    @NotNull
    @Override
    public ResourceLocation getAnimationResource(@NotNull DroneRelayEntity animatable) {
        return ANIMATION;
    }
}
