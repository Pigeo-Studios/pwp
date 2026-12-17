package com.pigeostudios.pwp.medicine.item;

import com.pigeostudios.pwp.medicine.effect.ModEffects;
import com.pigeostudios.pwp.medicine.event.EventHandler;
import com.pigeostudios.pwp.medicine.item.client.BandageRenderer;
import com.pigeostudios.pwp.medicine.sound.ModSounds;
import com.pigeostudios.pwp.medicine.util.ClientUtils;
import com.pigeostudios.pwp.warfare.events.DownedHandler;
import com.pigeostudios.pwp.warfare.events.MatchPauseGuard;
import com.pigeostudios.pwp.warfare.match.CombatRules;
import com.pigeostudios.pwp.warfare.server.DragService;
import com.pigeostudios.pwp.warfare.server.ReviveFeedback;
import com.pigeostudios.pwp.warfare.stats.MatchStatsTracker;
import com.pigeostudios.pwp.warfare.util.Downed;
import com.pigeostudios.pwp.warfare.util.LineOfSight;
import com.pwp.api.util.PlayerFeedback;
import java.util.function.Consumer;
import net.minecraft.ChatFormatting;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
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
 * Бинт: лечит себя или союзника и поднимает раненого. Поднять бинтом может любой боец своей команды
 * ({@link CombatRules#BANDAGE_REVIVE_TICKS}), аптечкой — только медик ({@code DownedHandler}).
 * Цель подъёма и перевязки запоминается в начале: взгляд по ходу её не меняет ({@link Patient}). Врага бинт не
 * лечит и не поднимает.
 */
public class BandageItem extends Item implements GeoItem {
    private static final String REVIVING_TAG = "Reviving";
    private static final String TARGET_TAG = "ReviveTarget";
    /** Перевязка сорвалась: цель ушла, умерла или упала в нок — бинт цел. */
    static final String HEAL_CANCELLED = "pwp_medicine.msg.heal_cancelled";

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache((GeoAnimatable) this);

    public BandageItem(Item.Properties pProperties) {
        super(pProperties);
    }

    public int getUseDuration(ItemStack pStack) {
        if (isReviving(pStack)) {
            return CombatRules.BANDAGE_REVIVE_TICKS;
        }
        return 60;
    }

    public UseAnim getUseAnimation(ItemStack pStack) {
        return UseAnim.BOW;
    }

    public InteractionResultHolder<ItemStack> use(Level pLevel, Player pPlayer, InteractionHand pUsedHand) {
        Player target = Patient.look(pPlayer);
        // враг — не цель (как в Squad): бинт на врага не действует, перевязываем себя
        Player toHeal = target != null && Patient.allied(pPlayer, target) ? target : pPlayer;
        if (target != null && Downed.is(target)) {
            if (!pLevel.isClientSide
                    && (pPlayer.getTeam() == null || !pPlayer.getTeam().isAlliedTo(target.getTeam()))) {
                if (pPlayer instanceof ServerPlayer sp) PlayerFeedback.deny(sp, "pwp_medicine.msg.cannot_revive_enemy");
                return InteractionResultHolder.fail(pPlayer.getItemInHand(pUsedHand));
            }
            startRevive(pPlayer.getItemInHand(pUsedHand), target);
            pLevel.playSound(
                    null,
                    pPlayer.getX(),
                    pPlayer.getY(),
                    pPlayer.getZ(),
                    ModSounds.BANDAGE_START.get(),
                    SoundSource.PLAYERS,
                    0.7f,
                    1.0f);
            pPlayer.startUsingItem(pUsedHand);
            return InteractionResultHolder.success(pPlayer.getItemInHand(pUsedHand));
        }
        if (toHeal.getHealth() >= 14.0f && !toHeal.hasEffect(ModEffects.BLEEDING.get())) {
            if (!pLevel.isClientSide) {
                if (toHeal == pPlayer) {
                    if (pPlayer instanceof ServerPlayer sp) PlayerFeedback.deny(sp, "pwp_medicine.msg.medkit_required");
                } else {
                    if (pPlayer instanceof ServerPlayer sp)
                        PlayerFeedback.deny(sp, "pwp_medicine.msg.no_bandage_needed");
                }
            }
            return InteractionResultHolder.fail(pPlayer.getItemInHand(pUsedHand));
        }
        // метки прерванного подъёма (сменил слот) не должны растянуть обычную перевязку
        clearRevive(pPlayer.getItemInHand(pUsedHand));
        Patient.remember(pPlayer.getItemInHand(pUsedHand), toHeal);
        pLevel.playSound(
                null,
                pPlayer.getX(),
                pPlayer.getY(),
                pPlayer.getZ(),
                ModSounds.BANDAGE_START.get(),
                SoundSource.PLAYERS,
                0.7f,
                1.0f);
        pPlayer.startUsingItem(pUsedHand);
        return InteractionResultHolder.success(pPlayer.getItemInHand(pUsedHand));
    }

    @Override
    public void onUseTick(Level level, LivingEntity user, ItemStack stack, int remainingTicks) {
        if (level.isClientSide || !(user instanceof ServerPlayer player)) return;
        if (MatchPauseGuard.isFrozen(player)) {
            // пауза матча: перевязка и подъём не идут, бинт цел
            boolean reviving = isReviving(stack);
            player.stopUsingItem();
            clearRevive(stack);
            if (reviving) ReviveFeedback.stop(player);
            PlayerFeedback.deny(player, "pwpwarfare.pause.denied");
            return;
        }
        if (!isReviving(stack)) {
            // цель перевязки — с начала: ушла, умерла, упала в нок — отмена без траты бинта
            Player patient = Patient.recall(player, stack);
            if (patient == null || (patient != player && Downed.is(patient))) {
                player.stopUsingItem();
                clearRevive(stack);
                PlayerFeedback.deny(player, HEAL_CANCELLED);
            }
            return;
        }
        long elapsed = CombatRules.BANDAGE_REVIVE_TICKS - remainingTicks;
        ServerPlayer target = reviveTarget(player, stack);
        switch (reviveStep(player, target, elapsed)) {
            case CONTINUE -> {
                if (elapsed % ReviveFeedback.PERIOD_TICKS == 0) {
                    ReviveFeedback.progress(
                            player, target, CombatRules.revivePercent(elapsed, CombatRules.BANDAGE_REVIVE_TICKS));
                }
            }
            case CANCEL_DISTANCE, CANCEL_STATE -> {
                player.stopUsingItem();
                clearRevive(stack);
                ReviveFeedback.stop(player);
                refuse(player, target);
            }
            case DONE -> {} // подъём делает finishUsingItem
        }
    }

    public ItemStack finishUsingItem(ItemStack pStack, Level pLevel, LivingEntity pEntityLiving) {
        if (isReviving(pStack)) {
            if (!pLevel.isClientSide && pEntityLiving instanceof ServerPlayer player) {
                ReviveFeedback.stop(player);
                finishRevive(pStack, player);
            }
            clearRevive(pStack);
            return pStack;
        }
        if (!pLevel.isClientSide && pEntityLiving instanceof ServerPlayer player) {
            // цель запомнена в начале перевязки; раненого обычной перевязкой не поднять — подъём начинают на нём
            Player toHeal = Patient.recall(player, pStack);
            Patient.forget(pStack);
            if (toHeal == null || (toHeal != player && Downed.is(toHeal))) {
                PlayerFeedback.deny(player, HEAL_CANCELLED);
                return pStack;
            }
            float currentHealth = toHeal.getHealth();
            if (currentHealth < 14.0f) {
                float healed = Math.min(14.0f, currentHealth + 6.0f) - currentHealth;
                toHeal.setHealth(currentHealth + healed);
                MatchStatsTracker.get().recordHealing(player, toHeal, currentHealth, toHeal.getHealth());
            }
            consume(pStack, player, toHeal);
        }
        return pStack;
    }

    private void finishRevive(ItemStack stack, ServerPlayer player) {
        ServerPlayer target = reviveTarget(player, stack);
        if (reviveStep(player, target, CombatRules.BANDAGE_REVIVE_TICKS) != CombatRules.ReviveStep.DONE) {
            refuse(player, target);
            return;
        }
        DownedHandler.revivePlayer(target);
        MatchStatsTracker.get().recordRevive(player);
        player.displayClientMessage(
                Component.translatable("pwp_medicine.msg.ally_revived").withStyle(ChatFormatting.GREEN), true);
        consume(stack, player, target);
    }

    /** Подъём сорвался: причина — только если раненый всё ещё лежит (поднял другой или умер — сообщать не о чем). */
    private static void refuse(ServerPlayer player, ServerPlayer target) {
        if (target != null && Downed.is(target)) {
            PlayerFeedback.deny(player, "pwpwarfare.revive.cancelled");
        }
    }

    /** Бинт израсходован: звук и остановка кровотечения у того, кого перевязали. */
    private static void consume(ItemStack stack, Player player, Player patient) {
        if (!player.getAbilities().instabuild) {
            stack.shrink(1);
        }
        player.level()
                .playSound(
                        null,
                        player.getX(),
                        player.getY(),
                        player.getZ(),
                        ModSounds.BANDAGE_FINISH.get(),
                        SoundSource.PLAYERS,
                        0.8f,
                        1.0f);
        patient.removeEffect(ModEffects.BLEEDING.get());
        EventHandler.BLEEDING_SOURCES.remove(patient.getUUID());
    }

    private static CombatRules.ReviveStep reviveStep(ServerPlayer player, ServerPlayer target, long elapsed) {
        boolean stateOk = target != null
                && target.isAlive()
                && Downed.is(target)
                && !DragService.isDragged(target)
                && player.isAlive()
                && !Downed.is(player)
                && player.level() == target.level()
                && player.getTeam() != null
                && target.getTeam() != null
                && player.getTeam().isAlliedTo(target.getTeam())
                && LineOfSight.clear(player, target);
        return CombatRules.reviveStep(
                elapsed, CombatRules.BANDAGE_REVIVE_TICKS, target == null ? 0 : player.distanceToSqr(target), stateOk);
    }

    private static ServerPlayer reviveTarget(ServerPlayer player, ItemStack stack) {
        CompoundTag tag = stack.getTag();
        return tag != null && tag.hasUUID(TARGET_TAG)
                ? player.server.getPlayerList().getPlayer(tag.getUUID(TARGET_TAG))
                : null;
    }

    private static void startRevive(ItemStack stack, Player target) {
        Patient.forget(stack);
        stack.getOrCreateTag().putBoolean(REVIVING_TAG, true);
        stack.getOrCreateTag().putUUID(TARGET_TAG, target.getUUID());
    }

    private static boolean isReviving(ItemStack stack) {
        return stack.getTag() != null && stack.getTag().getBoolean(REVIVING_TAG);
    }

    /** Снять все метки цели: подъёма и перевязки. */
    private static void clearRevive(ItemStack stack) {
        stack.removeTagKey(REVIVING_TAG);
        stack.removeTagKey(TARGET_TAG);
        Patient.forget(stack);
    }

    public void releaseUsing(ItemStack pStack, Level pLevel, LivingEntity pEntityLiving, int pTimeCharged) {
        if (isReviving(pStack) && pEntityLiving instanceof ServerPlayer player) ReviveFeedback.stop(player);
        clearRevive(pStack);
    }

    /**
     * Любая остановка использования (Forge), в том числе смена слота посреди перевязки — тогда {@link #releaseUsing}
     * не вызывается: метки цели снимаем, иначе бинт с меткой не складывается в стопку с остальными.
     */
    @Override
    public void onStopUsing(ItemStack stack, LivingEntity entity, int count) {
        if (isReviving(stack) && entity instanceof ServerPlayer player) ReviveFeedback.stop(player);
        clearRevive(stack);
    }

    @OnlyIn(Dist.CLIENT)
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController[] {
            new AnimationController((GeoAnimatable) this, "controller", 0, event -> {
                Player player = ClientUtils.getClientPlayer();
                if (player != null
                        && player.isUsingItem()
                        && player.getUseItem().is((Item) this)) {
                    return event.setAndContinue(RawAnimation.begin().thenLoop("use"));
                }
                return event.setAndContinue(RawAnimation.begin().thenLoop("idle"));
            })
        });
    }

    public InteractionResult interactLivingEntity(
            ItemStack pStack, Player pPlayer, LivingEntity pInteractionTarget, InteractionHand pUsedHand) {
        if (pInteractionTarget instanceof Player target) {
            // сквозь стену не лечат и не поднимают: честный клиент так не нацелится — без сообщения
            if (!LineOfSight.clear(pPlayer, target)) return InteractionResult.PASS;
            if (Downed.is(target)) {
                if (!pPlayer.level().isClientSide
                        && (pPlayer.getTeam() == null || !pPlayer.getTeam().isAlliedTo(target.getTeam()))) {
                    if (pPlayer instanceof ServerPlayer sp)
                        PlayerFeedback.deny(sp, "pwp_medicine.msg.cannot_revive_enemy");
                    return InteractionResult.FAIL;
                }
                startRevive(pPlayer.getItemInHand(pUsedHand), target);
                pPlayer.level()
                        .playSound(
                                null,
                                pPlayer.getX(),
                                pPlayer.getY(),
                                pPlayer.getZ(),
                                ModSounds.BANDAGE_START.get(),
                                SoundSource.PLAYERS,
                                0.7f,
                                1.0f);
                pPlayer.startUsingItem(pUsedHand);
                return InteractionResult.SUCCESS;
            }
            // враг — не цель (как в Squad): дальше обычное use() — перевязка себя
            if (!Patient.allied(pPlayer, target)) return InteractionResult.PASS;
            if (target.getHealth() >= 14.0f && !target.hasEffect(ModEffects.BLEEDING.get())) {
                if (!pPlayer.level().isClientSide) {
                    if (pPlayer instanceof ServerPlayer sp)
                        PlayerFeedback.deny(sp, "pwp_medicine.msg.no_bandage_needed");
                }
                return InteractionResult.FAIL;
            }
            clearRevive(pPlayer.getItemInHand(pUsedHand));
            Patient.remember(pPlayer.getItemInHand(pUsedHand), target);
            pPlayer.level()
                    .playSound(
                            null,
                            pPlayer.getX(),
                            pPlayer.getY(),
                            pPlayer.getZ(),
                            ModSounds.BANDAGE_START.get(),
                            SoundSource.PLAYERS,
                            0.7f,
                            1.0f);
            pPlayer.startUsingItem(pUsedHand);
            return InteractionResult.SUCCESS;
        }
        return InteractionResult.PASS;
    }

    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return this.cache;
    }

    @OnlyIn(Dist.CLIENT)
    public void initializeClient(Consumer<IClientItemExtensions> consumer) {
        consumer.accept(new IClientItemExtensions() {
            private BandageRenderer renderer;

            public BlockEntityWithoutLevelRenderer getCustomRenderer() {
                if (this.renderer == null) {
                    this.renderer = new BandageRenderer();
                }
                return this.renderer;
            }
        });
    }
}
