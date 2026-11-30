package ru.lavafrai.uncomplicatedfpv.entity;

import com.atsuishio.superbwarfare.entity.vehicle.DroneEntity;
import java.util.Collection;
import java.util.Iterator;
import java.util.Set;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import ru.lavafrai.uncomplicatedfpv.UncomplicatedFpv;
import ru.lavafrai.uncomplicatedfpv.compat.SbwVehicleCompat;

public final class FpvDroneEntity extends AddonDroneEntity {
    @NotNull
    public static final FpvDroneEntity.Companion Companion = new FpvDroneEntity.Companion();

    private int failsafeTicks;
    private static final double FAILSAFE_GRAVITY = 0.08;
    private static final double FAILSAFE_AIR_DRAG = 0.995;
    private static final double MAX_FAILSAFE_FALL_SPEED = 0.4;
    private static final int MIN_FAILSAFE_CRASH_TICKS = 6;
    private static final float MAX_HEALTH = 0.1F;

    @NotNull
    private static final Set<String> ALLOWED_ATTACHMENTS;

    public FpvDroneEntity(@NotNull EntityType<? extends DroneEntity> type, @NotNull Level level) {
        super(type, level);
    }

    @NotNull
    @Override
    public ResourceLocation getModelResource() {
        return UncomplicatedFpv.Companion.id("geo/fpv_drone.geo.json");
    }

    @NotNull
    @Override
    public ResourceLocation getTextureResource() {
        return UncomplicatedFpv.Companion.id("textures/entity/fpv_drone.png");
    }

    @Override
    public float getMaxHealth() {
        return 0.1F;
    }

    @Override
    public void readAdditionalSaveData(@NotNull CompoundTag compound) {
        super.readAdditionalSaveData(compound);
        SbwVehicleCompat.clampHealth(this);
    }

    @NotNull
    @Override
    protected Set<String> getAllowedAttachments() {
        return ALLOWED_ATTACHMENTS;
    }

    @Override
    public void baseTick() {
        if (!this.level().isClientSide && this.getFire() && !this.canDetonateNow()) {
            this.setFire(false);
        }

        if (!this.level().isClientSide && this.isSignalLost() && !this.getFire()) {
            this.prepareFailsafeTick();
        }

        super.baseTick();
        if (!this.isRemoved()) {
            if (!this.level().isClientSide && this.isSignalLost()) {
                this.failsafeTicks++;
                this.applyFailsafeFall();
                if (this.shouldCrashFromFailsafe()) {
                    this.crashFromFailsafe();
                }
            } else {
                this.failsafeTicks = 0;
            }
        }
    }

    @Override
    protected boolean enterSignalLostState(@Nullable ServerPlayer controller) {
        this.failsafeTicks = 0;
        this.handleSignalLoss(controller);
        this.prepareFailsafeTick();
        return false;
    }

    @Override
    protected void tickSignalLostState(@Nullable ServerPlayer controller) {
        this.prepareFailsafeTick();
    }

    @Override
    protected void exitSignalLostState(@Nullable ServerPlayer controller) {
        this.failsafeTicks = 0;
    }

    private final void prepareFailsafeTick() {
        this.prepareSignalLostFallTick();
    }

    private final void applyFailsafeFall() {
        this.applySignalLostFall(0.08, 0.995, 0.4);
    }

    private final boolean shouldCrashFromFailsafe() {
        return this.failsafeTicks > 6 && (this.horizontalCollision || this.verticalCollision || this.onGround());
    }

    private final void crashFromFailsafe() {
        boolean hasPayload = this.hasExplosivePayload();
        if (hasPayload) {
            this.destroy();
        } else {
            this.handleSignalLoss(null);
            this.createCustomExplosion().radius(1.25F).damage(3.0F).explode();
            this.discard();
        }
    }

    private final boolean hasExplosivePayload() {
        ItemStack currentItem = this.currentAttachedItem();
        if (currentItem != null
                && !currentItem.isEmpty()
                && ALLOWED_ATTACHMENTS.contains(itemIdOf(currentItem))
                && this.hasAmmoLoaded()) {
            return true;
        } else {
            EntityDataAccessor<String> var10000 = AddonDroneEntity.Companion.getDisplayEntityAccessor();
            String var11;
            if (var10000 != null) {
                var it = var10000;
                var11 = this.entityData.get(it);
            } else {
                var11 = null;
            }

            if (var11 == null) {
                var11 = "";
            }

            String display = var11;
            if (this.hasAmmoLoaded()) {
                if (ALLOWED_ATTACHMENTS.contains(display)) {
                    return true;
                }

                var $this$any$iv = ALLOWED_ATTACHMENTS;
                boolean var12;
                if ($this$any$iv instanceof Collection && ((Collection) $this$any$iv).isEmpty()) {
                    var12 = false;
                } else {
                    Iterator var9 = $this$any$iv.iterator();

                    while (true) {
                        if (!var9.hasNext()) {
                            var12 = false;
                            break;
                        }

                        Object element$iv = var9.next();
                        String it = (String) element$iv;
                        if (display.contains((it.indexOf(':') >= 0 ? it.substring(it.indexOf(':') + 1) : it))) {
                            var12 = true;
                            break;
                        }
                    }
                }

                if (var12) {
                    return true;
                }
            }

            return false;
        }
    }

    private final boolean canDetonateNow() {
        ItemStack currentItem = this.currentAttachedItem();
        if (currentItem != null && !currentItem.isEmpty() && ALLOWED_ATTACHMENTS.contains(itemIdOf(currentItem))) {
            return this.hasAmmoLoaded();
        } else {
            EntityDataAccessor<String> var10000 = AddonDroneEntity.Companion.getDisplayEntityAccessor();
            String var11;
            if (var10000 != null) {
                var it = var10000;
                var11 = this.entityData.get(it);
            } else {
                var11 = null;
            }

            if (var11 == null) {
                var11 = "";
            }

            String display = var11;
            if (this.hasAmmoLoaded()) {
                if (ALLOWED_ATTACHMENTS.contains(display)) {
                    return true;
                }

                var $this$any$iv = ALLOWED_ATTACHMENTS;
                boolean var12;
                if ($this$any$iv instanceof Collection && ((Collection) $this$any$iv).isEmpty()) {
                    var12 = false;
                } else {
                    Iterator var9 = $this$any$iv.iterator();

                    while (true) {
                        if (!var9.hasNext()) {
                            var12 = false;
                            break;
                        }

                        Object element$iv = var9.next();
                        String it = (String) element$iv;
                        if (display.contains((it.indexOf(':') >= 0 ? it.substring(it.indexOf(':') + 1) : it))) {
                            var12 = true;
                            break;
                        }
                    }
                }

                if (var12) {
                    return true;
                }
            }

            return false;
        }
    }

    private final boolean hasAmmoLoaded() {
        EntityDataAccessor<Integer> var10000 = AddonDroneEntity.Companion.getAmmoAccessor();
        if (var10000 == null) {
            return false;
        } else {
            var ammoAccessor = var10000;
            return this.entityData.get(ammoAccessor) > 0;
        }
    }

    static {
        String[] var0 = new String[] {
            "superbwarfare:rpg_rocket_standard", "superbwarfare:rpg_rocket_tbg", "superbwarfare:mortar_shell"
        };
        ALLOWED_ATTACHMENTS = Set.of(var0);
    }

    public static final class Companion {
        private Companion() {}
    }
}
