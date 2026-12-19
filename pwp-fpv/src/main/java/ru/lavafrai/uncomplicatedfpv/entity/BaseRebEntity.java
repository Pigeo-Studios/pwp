package ru.lavafrai.uncomplicatedfpv.entity;

import java.util.function.Supplier;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraftforge.items.ItemHandlerHelper;
import org.jetbrains.annotations.NotNull;
import ru.lavafrai.uncomplicatedfpv.registry.ModSounds;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.core.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.core.animation.AnimatableManager.ControllerRegistrar;
import software.bernie.geckolib.core.animation.AnimationController;
import software.bernie.geckolib.core.animation.AnimationState;
import software.bernie.geckolib.core.animation.RawAnimation;
import software.bernie.geckolib.core.object.PlayState;
import software.bernie.geckolib.util.GeckoLibUtil;

public abstract class BaseRebEntity<T extends BaseRebEntity<T>> extends Entity implements GeoEntity {
    @NotNull
    public static final BaseRebEntity.Companion Companion = new BaseRebEntity.Companion();

    @NotNull
    private final Supplier<? extends Item> itemProvider;

    @NotNull
    private final String enabledTranslationKey;

    @NotNull
    private final String disabledTranslationKey;

    private final float maxHealthValue;

    @NotNull
    private final AnimatableInstanceCache cache;

    private boolean wasOnGround;
    private boolean hasPlayedPlacementSound;

    @NotNull
    private static final EntityDataAccessor<Boolean> IS_ENABLED;

    @NotNull
    private static final EntityDataAccessor<Float> HEALTH;

    public BaseRebEntity(
            @NotNull EntityType<? extends T> type,
            @NotNull Level level,
            @NotNull Supplier<? extends Item> itemProvider,
            @NotNull String enabledTranslationKey,
            @NotNull String disabledTranslationKey,
            float maxHealthValue) {
        super(type, level);
        this.itemProvider = itemProvider;
        this.enabledTranslationKey = enabledTranslationKey;
        this.disabledTranslationKey = disabledTranslationKey;
        this.maxHealthValue = maxHealthValue;
        AnimatableInstanceCache var10001 = GeckoLibUtil.createInstanceCache(this);
        this.cache = var10001;
        this.setNoGravity(false);
        this.entityData.set(IS_ENABLED, true);
        this.entityData.set(HEALTH, this.maxHealthValue);
    }

    @Override
    public void onAddedToWorld() {
        super.onAddedToWorld();
        if (jamsSignal()) RebRegistry.add(this);
    }

    @Override
    public void onRemovedFromWorld() {
        super.onRemovedFromWorld();
        if (jamsSignal()) RebRegistry.remove(this);
    }

    /**
     * Глушит ли сигнал дронов (встаёт в {@link RebRegistry}). PWP: ретранслятор ({@link DroneRelayEntity}) — та же
     * установка (здоровье, вкл/выкл, разбор), но не глушилка.
     */
    protected boolean jamsSignal() {
        return true;
    }

    @Override
    protected void defineSynchedData() {
        this.entityData.define(IS_ENABLED, true);
        this.entityData.define(HEALTH, this.maxHealthValue);
    }

    public final boolean isEnabled() {
        Object var10000 = this.entityData.get(IS_ENABLED);
        return (Boolean) var10000;
    }

    public final void setEnabled(boolean enabled) {
        this.entityData.set(IS_ENABLED, enabled);
    }

    public final float getHealth() {
        Object var10000 = this.entityData.get(HEALTH);
        return ((Number) var10000).floatValue();
    }

    public final void setHealth(float health) {
        this.entityData.set(HEALTH, Mth.clamp(health, 0.0F, this.getMaxHealth()));
    }

    public final float getMaxHealth() {
        return this.maxHealthValue;
    }

    @Override
    public boolean hurt(@NotNull DamageSource source, float amount) {
        if (this.isInvulnerableTo(source)) {
            return false;
        } else if (!this.level().isClientSide && this.getHealth() > 0.0F) {
            this.setHealth(this.getHealth() - amount);
            if (this.getHealth() <= 0.0F) {
                this.discard();
            }

            return true;
        } else {
            return false;
        }
    }

    @Override
    public boolean isPickable() {
        return true;
    }

    @Override
    public boolean canBeCollidedWith() {
        return true;
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    public boolean shouldRenderAtSqrDistance(double distance) {
        return true;
    }

    @NotNull
    @Override
    public InteractionResult interact(@NotNull Player player, @NotNull InteractionHand hand) {
        if (player.isShiftKeyDown()) {
            if (!this.level().isClientSide) {
                if (!player.getAbilities().instabuild) {
                    ItemHandlerHelper.giveItemToPlayer(player, new ItemStack(this.itemProvider.get()));
                }

                this.discard();
            }

            InteractionResult var7 = InteractionResult.sidedSuccess(this.level().isClientSide);
            return var7;
        } else {
            if (!this.level().isClientSide && player instanceof ServerPlayer) {
                boolean enabled = !this.isEnabled();
                this.setEnabled(enabled);
                SoundEvent message = enabled ? ModSounds.REB_TOGGLE_ON.get() : ModSounds.REB_TOGGLE_OFF.get();
                String messagex = enabled ? this.enabledTranslationKey : this.disabledTranslationKey;
                this.level()
                        .playSound(
                                null, this.getX(), this.getY(), this.getZ(), message, SoundSource.BLOCKS, 1.0F, 1.0F);
                ((ServerPlayer) player).displayClientMessage(Component.translatable(messagex), true);
            }

            InteractionResult var10000 = InteractionResult.sidedSuccess(this.level().isClientSide);
            return var10000;
        }
    }

    @Override
    public void tick() {
        super.tick();
        boolean isOnGround = this.onGround();
        if (isOnGround && !this.wasOnGround && !this.hasPlayedPlacementSound && !this.level().isClientSide) {
            this.playPlacementSound();
            this.hasPlayedPlacementSound = true;
        }

        this.wasOnGround = isOnGround;
        if (!isOnGround) {
            this.setDeltaMovement(this.getDeltaMovement().add(0.0, -0.04, 0.0));
            this.move(MoverType.SELF, this.getDeltaMovement());
        } else {
            this.setDeltaMovement(0.0, 0.0, 0.0);
        }
    }

    private final void playPlacementSound() {
        SoundEvent var2 =
                this.random.nextBoolean() ? ModSounds.REB_PLACEMENT_01.get() : ModSounds.REB_PLACEMENT_02.get();
        this.level().playSound(null, this.getX(), this.getY(), this.getZ(), var2, SoundSource.BLOCKS, 1.0F, 1.0F);
    }

    @Override
    protected void readAdditionalSaveData(@NotNull CompoundTag tag) {
        if (tag.contains("IsEnabled")) {
            this.setEnabled(tag.getBoolean("IsEnabled"));
        }

        if (tag.contains("Health")) {
            this.setHealth(tag.getFloat("Health"));
        } else {
            this.setHealth(this.getMaxHealth());
        }

        this.hasPlayedPlacementSound = true;
    }

    @Override
    protected void addAdditionalSaveData(@NotNull CompoundTag tag) {
        tag.putBoolean("IsEnabled", this.isEnabled());
        tag.putFloat("Health", this.getHealth());
    }

    @Override
    public void registerControllers(@NotNull ControllerRegistrar data) {
        AnimationController[] var2 = new AnimationController[] {
            new AnimationController<>(
                    this, "on_off_controller", 0, a0 -> BaseRebEntity.registerControllers$lambda$0(this, a0))
        };
        data.add(var2);
    }

    @NotNull
    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return this.cache;
    }

    private static final PlayState registerControllers$lambda$0(BaseRebEntity this$0, AnimationState state) {
        return state.setAndContinue(RawAnimation.begin().thenPlay(this$0.isEnabled() ? "on" : "off"));
    }

    static {
        EntityDataAccessor var10000 = SynchedEntityData.defineId(BaseRebEntity.class, EntityDataSerializers.BOOLEAN);
        IS_ENABLED = var10000;
        var10000 = SynchedEntityData.defineId(BaseRebEntity.class, EntityDataSerializers.FLOAT);
        HEALTH = var10000;
    }

    public static final class Companion {
        private Companion() {}
    }
}
