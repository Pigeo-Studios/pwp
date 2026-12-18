package ru.lavafrai.uncomplicatedfpv.entity;

import com.atsuishio.superbwarfare.entity.vehicle.DroneEntity;
import java.util.Objects;
import java.util.Set;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraftforge.items.ItemHandlerHelper;
import org.jetbrains.annotations.NotNull;
import ru.lavafrai.uncomplicatedfpv.UncomplicatedFpv;

public final class MavicDroneWithDropEntity extends AddonDroneEntity {
    @NotNull
    public static final MavicDroneWithDropEntity.Companion Companion = new MavicDroneWithDropEntity.Companion();

    private static final int MAX_GRENADES = 2;
    // PWP: без связи Mavic не падает камнем (было до 25 м/с), а как DJI в failsafe — гасит снос и садится сам
    // ~3 м/с. Сел — лежит на месте обрыва: оператор может дойти и забрать, враг — подобрать.
    private static final double MAVIC_FAILSAFE_GRAVITY = 0.02;
    private static final double MAVIC_FAILSAFE_AIR_DRAG = 0.92;
    private static final double MAVIC_MAX_FAILSAFE_FALL_SPEED = 0.15;

    @NotNull
    private static final Set<String> ALLOWED_ATTACHMENTS;

    public MavicDroneWithDropEntity(@NotNull EntityType<? extends DroneEntity> type, @NotNull Level level) {
        super(type, level);
    }

    @NotNull
    @Override
    public ResourceLocation getModelResource() {
        return UncomplicatedFpv.Companion.id("geo/mavic_drone_with_drop.geo.json");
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
        return ALLOWED_ATTACHMENTS;
    }

    @NotNull
    @Override
    public InteractionResult interact(@NotNull Player player, @NotNull InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        String itemId = itemIdOf(stack);
        if (!stack.isEmpty()
                && !player.isCrouching()
                && Objects.equals(itemId, "superbwarfare:rgo_grenade")
                && ALLOWED_ATTACHMENTS.contains(itemId)) {
            EntityDataAccessor<Integer> ammoAccessor = AddonDroneEntity.Companion.getAmmoAccessor();
            Integer var10000;
            if (ammoAccessor != null) {
                var10000 = this.entityData.get(ammoAccessor);
            } else {
                var10000 = null;
            }

            Integer currentAmmo = var10000;
            if (currentAmmo != null && currentAmmo >= 2) {
                if (!this.level().isClientSide) {
                    player.displayClientMessage(
                            Component.translatable("tips.uncomplicatedfpv.drone.max_grenades_reached")
                                    .withStyle(ChatFormatting.RED),
                            true);
                }

                InteractionResult var10 = InteractionResult.sidedSuccess(this.level().isClientSide);
                return var10;
            }
        }

        InteractionResult result = super.interact(player, hand);
        if (!stack.isEmpty() && Objects.equals(itemId, "superbwarfare:rgo_grenade") && !this.level().isClientSide) {
            this.clampGrenadeAmmo(stack, player);
        }

        return result;
    }

    @Override
    public void baseTick() {
        if (!this.level().isClientSide && this.getFire() && !this.canDropNow()) {
            this.setFire(false);
        }

        if (!this.level().isClientSide && this.isSignalLost()) {
            this.prepareSignalLostFallTick();
        }

        super.baseTick();
        if (!this.level().isClientSide) {
            ItemStack currentItem = this.currentAttachedItem();
            if (currentItem != null
                    && !currentItem.isEmpty()
                    && Objects.equals(itemIdOf(currentItem), "superbwarfare:rgo_grenade")) {
                this.clampGrenadeAmmo(currentItem, null);
            }

            if (this.isSignalLost()) {
                this.applySignalLostFall(
                        MAVIC_FAILSAFE_GRAVITY, MAVIC_FAILSAFE_AIR_DRAG, MAVIC_MAX_FAILSAFE_FALL_SPEED);
            }
        }
    }

    public final boolean hasDropAmmo() {
        return this.canDropNow();
    }

    private final boolean canDropNow() {
        ItemStack currentItem = this.currentAttachedItem();
        if (currentItem != null
                && !currentItem.isEmpty()
                && Objects.equals(itemIdOf(currentItem), "superbwarfare:rgo_grenade")) {
            EntityDataAccessor<Integer> var10000 = AddonDroneEntity.Companion.getAmmoAccessor();
            if (var10000 == null) {
                return false;
            } else {
                var ammoAccessor = var10000;
                return this.entityData.get(ammoAccessor) > 0;
            }
        } else {
            return false;
        }
    }

    private final void clampGrenadeAmmo(ItemStack stack, Player player) {
        EntityDataAccessor<Integer> var10000 = AddonDroneEntity.Companion.getAmmoAccessor();
        if (var10000 != null) {
            var ammoAccessor = var10000;
            var10000 = AddonDroneEntity.Companion.getMaxAmmoAccessor();
            if (var10000 != null) {
                var maxAmmoAccessor = var10000;
                Integer currentAmmo = this.entityData.get(ammoAccessor);
                Integer maxAmmo = this.entityData.get(maxAmmoAccessor);
                if (currentAmmo > 2) {
                    int excess = currentAmmo - 2;
                    this.entityData.set(ammoAccessor, 2);
                    if (player != null && !player.isCreative()) {
                        for (int var8 = 0; var8 < excess; var8++) {
                            ItemHandlerHelper.giveItemToPlayer(player, stack.copyWithCount(1));
                        }
                    }
                }

                byte var11 = 2;
                if (maxAmmo == null || maxAmmo != var11) {
                    this.entityData.set(maxAmmoAccessor, 2);
                }
            }
        }
    }

    static {
        String[] var0 =
                new String[] {"superbwarfare:medical_kit", "superbwarfare:rgo_grenade", "superbwarfare:blu_43_mine"};
        ALLOWED_ATTACHMENTS = Set.of(var0);
    }

    public static final class Companion {
        private Companion() {}
    }
}
