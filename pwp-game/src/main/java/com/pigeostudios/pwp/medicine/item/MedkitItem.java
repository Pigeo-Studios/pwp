package com.pigeostudios.pwp.medicine.item;

import com.pigeostudios.pwp.medicine.config.PWPConfig;
import com.pigeostudios.pwp.medicine.effect.ModEffects;
import com.pigeostudios.pwp.medicine.item.client.MedkitRenderer;
import com.pigeostudios.pwp.medicine.sound.ModSounds;
import com.pigeostudios.pwp.warfare.events.MatchPauseGuard;
import com.pigeostudios.pwp.warfare.util.Downed;
import com.pwp.api.util.PlayerFeedback;
import java.util.function.Consumer;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.level.Level;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.extensions.common.IClientItemExtensions;
import software.bernie.geckolib.animatable.GeoItem;
import software.bernie.geckolib.core.animatable.GeoAnimatable;
import software.bernie.geckolib.core.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.core.animation.AnimatableManager;
import software.bernie.geckolib.core.animation.AnimationController;
import software.bernie.geckolib.core.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

/**
 * Аптечка: лечит себя или союзника, пока удерживается. Цель — с начала удержания ({@link Patient}); врага не лечит,
 * раненого не лечит (его поднимает медик — {@code DownedHandler}), на паузе матча не работает.
 */
public class MedkitItem extends Item implements GeoItem {
    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache((GeoAnimatable) this);

    public MedkitItem(Item.Properties props) {
        super(props);
    }

    public int getUseDuration(ItemStack stack) {
        return 72000;
    }

    public UseAnim getUseAnimation(ItemStack pStack) {
        return UseAnim.BOW;
    }

    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        // цель — один раз, в начале: свой боец под взглядом (не за стеной), иначе себя; враг — не цель
        Player target = Patient.look(player);
        Patient.remember(stack, target != null && Patient.allied(player, target) ? target : player);
        player.startUsingItem(hand);
        return InteractionResultHolder.success(stack);
    }

    public void onUseTick(Level level, LivingEntity entity, ItemStack stack, int count) {
        if (!level.isClientSide && entity instanceof ServerPlayer player) {
            if (MatchPauseGuard.isFrozen(player) || !player.isAlive() || Downed.is(player)) {
                // пауза матча (или сам медик выбыл): лечение не идёт
                player.stopUsingItem();
                Patient.forget(stack);
                if (MatchPauseGuard.isFrozen(player)) PlayerFeedback.deny(player, "pwpwarfare.pause.denied");
                return;
            }
            Player toHeal = Patient.recall(player, stack);
            if (toHeal == null) {
                // цель с начала ушла, умерла или сменила сторону — отмена
                player.stopUsingItem();
                Patient.forget(stack);
                PlayerFeedback.deny(player, BandageItem.HEAL_CANCELLED);
                return;
            }
            // раненого поднимают (DownedHandler, удержание аптечки на нём), а не лечат
            if (toHeal != player && Downed.is(toHeal)) return;
            if (toHeal.hasEffect(ModEffects.BLEEDING.get())) {
                if (player.tickCount % 20 == 0) {
                    PlayerFeedback.deny(player, "pwp_medicine.msg.target_bleeding");
                }
                return;
            }
            int applyTime = PWPConfig.MEDKIT_APPLY_TIME.get();
            int used = this.getUseDuration(stack) - count;
            if (used > 0 && used % applyTime == 0 && toHeal.getHealth() < toHeal.getMaxHealth()) {
                float before = toHeal.getHealth();
                toHeal.heal(2.0f);
                com.pigeostudios.pwp.warfare.stats.MatchStatsTracker.get()
                        .recordHealing(player, toHeal, before, toHeal.getHealth());
                level.playSound(
                        null,
                        player.getX(),
                        player.getY(),
                        player.getZ(),
                        ModSounds.MEDKIT_APPLY.get(),
                        SoundSource.PLAYERS,
                        0.6f,
                        1.0f);
            }
        }
    }

    public void releaseUsing(ItemStack stack, Level level, LivingEntity entity, int timeLeft) {
        Patient.forget(stack);
    }

    /** Любая остановка использования, в том числе смена слота (без {@link #releaseUsing}): метку цели снять. */
    @Override
    public void onStopUsing(ItemStack stack, LivingEntity entity, int count) {
        Patient.forget(stack);
    }

    @OnlyIn(Dist.CLIENT)
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController[] {
            new AnimationController((GeoAnimatable) this, "controller", 4, event -> {
                net.minecraft.client.player.LocalPlayer player = net.minecraft.client.Minecraft.getInstance().player;
                if (player != null
                        && player.isUsingItem()
                        && player.getUseItem().is((Item) this)) {
                    return event.setAndContinue(RawAnimation.begin().thenPlayAndHold("use_start"));
                }
                if (event.getController().getCurrentAnimation() != null
                        && event.getController()
                                .getCurrentAnimation()
                                .animation()
                                .name()
                                .equals("use_start")) {
                    return event.setAndContinue(RawAnimation.begin().thenPlay("use_end"));
                }
                return event.setAndContinue(RawAnimation.begin().thenLoop("idle"));
            })
        });
    }

    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return this.cache;
    }

    @OnlyIn(Dist.CLIENT)
    public void initializeClient(Consumer<IClientItemExtensions> consumer) {
        consumer.accept(new IClientItemExtensions() {
            private MedkitRenderer renderer;

            public BlockEntityWithoutLevelRenderer getCustomRenderer() {
                if (this.renderer == null) {
                    this.renderer = new MedkitRenderer();
                }
                return this.renderer;
            }
        });
    }
}
