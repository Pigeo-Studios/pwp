package ru.lavafrai.uncomplicatedfpv.entity;

import com.atsuishio.superbwarfare.entity.vehicle.DroneEntity;
import java.util.Set;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.NotNull;
import ru.lavafrai.uncomplicatedfpv.UncomplicatedFpv;

public final class MavicDroneNoDropEntity extends AddonDroneEntity {
    @NotNull
    public static final MavicDroneNoDropEntity.Companion Companion = new MavicDroneNoDropEntity.Companion();

    // PWP: без связи Mavic не падает камнем (было до 25 м/с), а как DJI в failsafe — гасит снос и садится сам
    // ~3 м/с. Сел — лежит на месте обрыва: оператор может дойти и забрать, враг — подобрать.
    private static final double MAVIC_FAILSAFE_GRAVITY = 0.02;
    private static final double MAVIC_FAILSAFE_AIR_DRAG = 0.92;
    private static final double MAVIC_MAX_FAILSAFE_FALL_SPEED = 0.15;

    public MavicDroneNoDropEntity(@NotNull EntityType<? extends DroneEntity> type, @NotNull Level level) {
        super(type, level);
    }

    @NotNull
    @Override
    public ResourceLocation getModelResource() {
        return UncomplicatedFpv.Companion.id("geo/mavic_drone_no_drop.geo.json");
    }

    @NotNull
    @Override
    public ResourceLocation getTextureResource() {
        return UncomplicatedFpv.Companion.id("textures/entity/mavic_drone.png");
    }

    @NotNull
    @Override
    protected ru.lavafrai.uncomplicatedfpv.entity.flight.VerticalFlight.Tuning flightTuning() {
        return ru.lavafrai.uncomplicatedfpv.entity.flight.VerticalFlight.Tuning.MAVIC;
    }

    @Override
    protected Set<String> getAllowedAttachments() {
        return Set.of();
    }

    @Override
    public void baseTick() {
        boolean hadFire = this.getFire();
        this.setFire(false);
        if (!this.level().isClientSide && this.isSignalLost()) {
            this.prepareSignalLostFallTick();
        }

        super.baseTick();
        if (hadFire) {
            this.setFire(false);
        }

        if (!this.level().isClientSide && this.isSignalLost()) {
            this.applySignalLostFall(MAVIC_FAILSAFE_GRAVITY, MAVIC_FAILSAFE_AIR_DRAG, MAVIC_MAX_FAILSAFE_FALL_SPEED);
        }
    }

    public static final class Companion {
        private Companion() {}
    }
}
