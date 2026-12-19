package ru.lavafrai.uncomplicatedfpv.registry;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityType.Builder;
import net.minecraft.world.entity.MobCategory;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;
import org.jetbrains.annotations.NotNull;
import ru.lavafrai.uncomplicatedfpv.UncomplicatedFpv;
import ru.lavafrai.uncomplicatedfpv.entity.DroneRelayEntity;
import ru.lavafrai.uncomplicatedfpv.entity.FpvDroneEntity;
import ru.lavafrai.uncomplicatedfpv.entity.MavicDroneNoDropEntity;
import ru.lavafrai.uncomplicatedfpv.entity.MavicDroneWithDropEntity;
import ru.lavafrai.uncomplicatedfpv.entity.RebEntity;
import ru.lavafrai.uncomplicatedfpv.entity.RebMiniEntity;
import ru.lavafrai.uncomplicatedfpv.entity.Shahed136Entity;

public final class ModEntityTypes {
    @NotNull
    public static final ModEntityTypes INSTANCE = new ModEntityTypes();

    @NotNull
    public static final DeferredRegister<EntityType<?>> ENTITY_TYPES;

    @NotNull
    public static final ResourceLocation DEFAULT_ANIMATION =
            UncomplicatedFpv.Companion.id("animations/drone.animation.json");

    @NotNull
    public static final RegistryObject<EntityType<MavicDroneWithDropEntity>> MAVIC_DRONE_WITH_DROP;

    @NotNull
    public static final RegistryObject<EntityType<MavicDroneNoDropEntity>> MAVIC_DRONE_NO_DROP;

    @NotNull
    public static final RegistryObject<EntityType<FpvDroneEntity>> FPV_DRONE;

    @NotNull
    public static final RegistryObject<EntityType<RebEntity>> REB;

    @NotNull
    public static final RegistryObject<EntityType<RebMiniEntity>> REB_MINI;

    @NotNull
    public static final RegistryObject<EntityType<Shahed136Entity>> SHAHED136;

    /** PWP: ретранслятор связи дронов. */
    @NotNull
    public static final RegistryObject<EntityType<DroneRelayEntity>> DRONE_RELAY;

    private ModEntityTypes() {}

    public static final void register(@NotNull IEventBus eventBus) {
        ENTITY_TYPES.register(eventBus);
    }

    private static final EntityType MAVIC_DRONE_WITH_DROP$lambda$0() {
        return Builder.of(MavicDroneWithDropEntity::new, MobCategory.MISC)
                .sized(0.8F, 0.35F)
                .setTrackingRange(512)
                .setShouldReceiveVelocityUpdates(true)
                .setUpdateInterval(1)
                .build(UncomplicatedFpv.Companion.id("mavic_drone_with_drop").toString());
    }

    private static final EntityType MAVIC_DRONE_NO_DROP$lambda$0() {
        return Builder.of(MavicDroneNoDropEntity::new, MobCategory.MISC)
                .sized(0.8F, 0.35F)
                .setTrackingRange(512)
                .setShouldReceiveVelocityUpdates(true)
                .setUpdateInterval(1)
                .build(UncomplicatedFpv.Companion.id("mavic_drone_no_drop").toString());
    }

    private static final EntityType FPV_DRONE$lambda$0() {
        return Builder.of(FpvDroneEntity::new, MobCategory.MISC)
                .sized(0.65F, 0.32F)
                .setTrackingRange(512)
                .setShouldReceiveVelocityUpdates(true)
                .setUpdateInterval(1)
                .build(UncomplicatedFpv.Companion.id("fpv_drone").toString());
    }

    private static final EntityType REB$lambda$0() {
        return Builder.of(RebEntity::new, MobCategory.MISC)
                .sized(1.0F, 2.0F)
                .setTrackingRange(64)
                .setShouldReceiveVelocityUpdates(true)
                .setUpdateInterval(1)
                .build(UncomplicatedFpv.Companion.id("reb").toString());
    }

    private static final EntityType REB_MINI$lambda$0() {
        return Builder.of(RebMiniEntity::new, MobCategory.MISC)
                .sized(0.6F, 1.0F)
                .setTrackingRange(64)
                .setShouldReceiveVelocityUpdates(true)
                .setUpdateInterval(1)
                .build(UncomplicatedFpv.Companion.id("reb_mini").toString());
    }

    private static final EntityType SHAHED136$lambda$0() {
        return Builder.of(Shahed136Entity::new, MobCategory.MISC)
                .sized(3.0F, 0.8F)
                .setTrackingRange(512)
                .setShouldReceiveVelocityUpdates(true)
                .setUpdateInterval(1)
                .build(UncomplicatedFpv.Companion.id("shahed136").toString());
    }

    private static EntityType<DroneRelayEntity> droneRelay() {
        return Builder.<DroneRelayEntity>of(DroneRelayEntity::new, MobCategory.MISC)
                .sized(1.0F, 4.5F)
                .setTrackingRange(128)
                .setShouldReceiveVelocityUpdates(true)
                .setUpdateInterval(1)
                .build(UncomplicatedFpv.Companion.id("drone_relay").toString());
    }

    static {
        DeferredRegister var10000 = DeferredRegister.create(ForgeRegistries.ENTITY_TYPES, "uncomplicatedfpv");
        ENTITY_TYPES = var10000;
        RegistryObject var0 =
                ENTITY_TYPES.register("mavic_drone_with_drop", ModEntityTypes::MAVIC_DRONE_WITH_DROP$lambda$0);
        MAVIC_DRONE_WITH_DROP = var0;
        RegistryObject var1 =
                ENTITY_TYPES.register("mavic_drone_no_drop", ModEntityTypes::MAVIC_DRONE_NO_DROP$lambda$0);
        MAVIC_DRONE_NO_DROP = var1;
        RegistryObject var2 = ENTITY_TYPES.register("fpv_drone", ModEntityTypes::FPV_DRONE$lambda$0);
        FPV_DRONE = var2;
        RegistryObject var3 = ENTITY_TYPES.register("reb", ModEntityTypes::REB$lambda$0);
        REB = var3;
        RegistryObject var4 = ENTITY_TYPES.register("reb_mini", ModEntityTypes::REB_MINI$lambda$0);
        REB_MINI = var4;
        RegistryObject var5 = ENTITY_TYPES.register("shahed136", ModEntityTypes::SHAHED136$lambda$0);
        SHAHED136 = var5;
        DRONE_RELAY = ENTITY_TYPES.register("drone_relay", ModEntityTypes::droneRelay);
    }
}
