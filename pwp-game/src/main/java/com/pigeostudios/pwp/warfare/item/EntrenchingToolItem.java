package com.pigeostudios.pwp.warfare.item;

import com.pigeostudios.pwp.warfare.block.AGSConstructionBlockEntity;
import com.pigeostudios.pwp.warfare.block.BarbedWireBlock;
import com.pigeostudios.pwp.warfare.block.BarbedWireBlockEntity;
import com.pigeostudios.pwp.warfare.block.HubBlock;
import com.pigeostudios.pwp.warfare.block.HubBlockEntity;
import com.pigeostudios.pwp.warfare.block.M2ConstructionBlockEntity;
import com.pigeostudios.pwp.warfare.block.ModBlocks;
import com.pigeostudios.pwp.warfare.block.MortarConstructionBlockEntity;
import com.pigeostudios.pwp.warfare.block.RebConstructionBlockEntity;
import com.pigeostudios.pwp.warfare.block.TOWConstructionBlockEntity;
import com.pigeostudios.pwp.warfare.block.VehicleStationBlock;
import com.pigeostudios.pwp.warfare.block.VehicleStationBlockEntity;
import com.pigeostudios.pwp.warfare.block.WallBlock;
import com.pigeostudios.pwp.warfare.block.WallBlockEntity;
import com.pigeostudios.pwp.warfare.client.ClientItemExtensions;
import com.pigeostudios.pwp.warfare.config.WarfareConfig;
import com.pigeostudios.pwp.warfare.data.state.WarfareData;
import com.pigeostudios.pwp.warfare.data.state.WarfareKeys;
import com.pigeostudios.pwp.warfare.sound.ModSounds;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Item.Properties;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.HitResult.Type;
import net.minecraftforge.client.extensions.common.IClientItemExtensions;
import software.bernie.geckolib.animatable.GeoItem;
import software.bernie.geckolib.animatable.SingletonGeoAnimatable;
import software.bernie.geckolib.core.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.core.animation.AnimatableManager.ControllerRegistrar;
import software.bernie.geckolib.core.animation.AnimationController;
import software.bernie.geckolib.core.animation.RawAnimation;
import software.bernie.geckolib.core.object.PlayState;
import software.bernie.geckolib.util.GeckoLibUtil;

// Предмет — сапёрная лопатка
// Используется для строительства укреплений (стены, FOB, турели)
public class EntrenchingToolItem extends Item implements GeoItem {
    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    public float getDestroySpeed(ItemStack stack, BlockState state) {
        return isWarfareConstruction(state) && !isConstructed(state) ? 20.0F : super.getDestroySpeed(stack, state);
    }

    public boolean shouldCauseReequipAnimation(ItemStack oldStack, ItemStack newStack, boolean slotChanged) {
        return !slotChanged && oldStack.getItem() == newStack.getItem()
                ? false
                : super.shouldCauseReequipAnimation(oldStack, newStack, slotChanged);
    }

    public EntrenchingToolItem() {
        super(new Properties().stacksTo(1));
        SingletonGeoAnimatable.registerSyncedAnimatable(this);
    }

    private long getOrAssignID(ItemStack stack, Level level) {
        if (!stack.getOrCreateTag().contains("GeckoLibID")) {
            stack.getOrCreateTag().putLong("GeckoLibID", level.getRandom().nextLong());
        }

        return stack.getOrCreateTag().getLong("GeckoLibID");
    }

    public boolean onEntitySwing(ItemStack stack, LivingEntity entity) {
        return true;
    }

    public int getUseDuration(ItemStack stack) {
        return 72000;
    }

    public UseAnim getUseAnimation(ItemStack stack) {
        return UseAnim.NONE;
    }

    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack itemstack = player.getItemInHand(hand);
        HitResult hit = player.pick(4.5, 0.0F, false);
        if (hit.getType() == Type.BLOCK) {
            BlockState state = level.getBlockState(((BlockHitResult) hit).getBlockPos());
            if (isWarfareConstruction(state)) {
                BlockEntity tbe = level.getBlockEntity(((BlockHitResult) hit).getBlockPos());
                String team = player.getTeam() != null ? player.getTeam().getName() : "NEUTRAL";
                String st = getStructureTeam(tbe);
                boolean enemy = !st.equals("NEUTRAL") && !st.equalsIgnoreCase(team) && !player.isCreative();
                var useAct = com.pigeostudios.pwp.warfare.build.ShovelRules.onUse(
                        isConstructed(state), enemy, isDismantling(tbe));
                if (useAct == com.pigeostudios.pwp.warfare.build.ShovelRules.Action.NONE) {
                    // ПКМ строит только свой каркас; разборка/подкоп — ЛКМ (ShovelService)
                    if (!level.isClientSide && player instanceof net.minecraft.server.level.ServerPlayer sp) {
                        com.pwp.api.util.PlayerFeedback.info(sp, "gui.pwpwarfare.prompt.use_lmb");
                    }
                    return InteractionResultHolder.pass(itemstack);
                }
                if (!level.isClientSide) {
                    long id = this.getOrAssignID(itemstack, level);
                    this.triggerAnim(player, id, "ShovelController", "dig");
                }

                player.startUsingItem(hand);
                return InteractionResultHolder.consume(itemstack);
            }
        }

        return InteractionResultHolder.pass(itemstack);
    }

    public void onUseTick(Level level, LivingEntity entity, ItemStack stack, int count) {
        if (entity instanceof Player player && !level.isClientSide) {
            if (player.pick(4.5, 0.0F, false) instanceof BlockHitResult blockHit) {
                BlockPos pos = blockHit.getBlockPos();
                BlockState state = level.getBlockState(pos);
                BlockEntity be = level.getBlockEntity(pos);
                if (isWarfareConstruction(state)) {
                    String playerTeam =
                            player.getTeam() != null ? player.getTeam().getName() : "NEUTRAL";
                    String structureTeam = getStructureTeam(be);
                    boolean isConstructed = isConstructed(state);
                    boolean isEnemy = !structureTeam.equals("NEUTRAL")
                            && !structureTeam.equalsIgnoreCase(playerTeam)
                            && !player.isCreative();

                    if (!isConstructed) {
                        if (isEnemy) {
                            this.stopDigging(player, stack);
                            return;
                        }

                        int elapsed = this.getUseDuration(stack) - count;
                        if (elapsed % 20 == 10) {
                            level.playSound(
                                    null,
                                    player.getX(),
                                    player.getY(),
                                    player.getZ(),
                                    (SoundEvent) ModSounds.SHOVEL_DIG.get(),
                                    SoundSource.PLAYERS,
                                    1.0F,
                                    1.0F);
                            ((ServerLevel) level)
                                    .sendParticles(
                                            new BlockParticleOption(ParticleTypes.BLOCK, state),
                                            pos.getX() + 0.5,
                                            pos.getY() + 1.1,
                                            pos.getZ() + 0.5,
                                            12,
                                            0.2,
                                            0.2,
                                            0.2,
                                            0.1);
                        }

                        if (player.isCreative()) {
                            this.addCreativeProgressToBE(be, 50);
                        } else {
                            this.addProgressToBE(be, player);
                            // сапёр строит вдвое быстрее: сверх общего хода стройки — ещё его собственный вклад.
                            // Через число «копающих» нельзя: у стен и ФОБа двое дают ×1,34, у колючки — ничего
                            int bonus = com.pigeostudios.pwp.warfare.build.ShovelRules.bonusProgress(
                                    WarfareData.of(player).getString(WarfareKeys.CURRENT_KIT),
                                    WarfareConfig.DIGGING_SPEED_MULTIPLIER.get());
                            if (bonus > 0) this.addCreativeProgressToBE(be, bonus);
                            if (player instanceof net.minecraft.server.level.ServerPlayer sp)
                                com.pigeostudios.pwp.warfare.stats.BuildCredit.work(sp, pos); // очки — по достройке
                        }
                    } else if (!isEnemy && isDismantling(be)) {
                        // своя постройка, которую начали разбирать, — досыпаем обратно (как в Squad)
                        int elapsed = this.getUseDuration(stack) - count;
                        if (elapsed % 20 == 10) {
                            level.playSound(
                                    null,
                                    player.getX(),
                                    player.getY(),
                                    player.getZ(),
                                    (SoundEvent) ModSounds.SHOVEL_DIG.get(),
                                    SoundSource.PLAYERS,
                                    1.0F,
                                    1.0F);
                        }
                        float mult = ((Double) WarfareConfig.DIGGING_SPEED_MULTIPLIER.get()).floatValue();
                        undoDismantle(be, player.isCreative() ? 50 : Math.max(1, (int) Math.ceil(mult)));
                        if (!isDismantling(be)) this.stopDigging(player, stack);
                    } else {
                        // готовая целая постройка: ПКМ не разбирает (ShovelRules.onUse) — это ЛКМ
                        this.stopDigging(player, stack);
                    }
                } else {
                    this.stopDigging(player, stack);
                }
            } else {
                this.stopDigging(player, stack);
            }
        }
    }

    public void releaseUsing(ItemStack stack, Level level, LivingEntity entity, int timeLeft) {
        this.stopDigging(entity, stack);
    }

    private void stopDigging(LivingEntity entity, ItemStack stack) {
        if (entity instanceof Player player && !player.level().isClientSide) {
            long id = this.getOrAssignID(stack, player.level());
            this.triggerAnim(player, id, "ShovelController", "stop");
            player.stopUsingItem();
        }
    }

    public void registerControllers(ControllerRegistrar controllers) {
        controllers.add(new AnimationController[] {
            new AnimationController(this, "ShovelController", 5, event -> PlayState.CONTINUE)
                    .triggerableAnim("dig", RawAnimation.begin().thenLoop("animation.shovel.dig"))
                    .triggerableAnim("stop", RawAnimation.begin().thenPlay("animation.nothing"))
        });
    }

    /** Постройка PWP, с которой работает лопата (и подсказка при наведении). */
    public static boolean isWarfareConstruction(BlockState state) {
        return state.is((Block) ModBlocks.HUB_BLOCK.get())
                || state.is((Block) ModBlocks.WALL_BLOCK.get())
                || state.is((Block) ModBlocks.WALL_SLAB_BLOCK.get())
                || state.is((Block) ModBlocks.CAMO_NET_BLOCK.get())
                || state.is((Block) ModBlocks.BARBED_WIRE_BLOCK.get())
                || state.is((Block) ModBlocks.M2_CONSTRUCTION_BLOCK.get())
                || state.is((Block) ModBlocks.AGS_CONSTRUCTION_BLOCK.get())
                || state.is((Block) ModBlocks.MORTAR_CONSTRUCTION_BLOCK.get())
                || state.is((Block) ModBlocks.TOW_CONSTRUCTION_BLOCK.get())
                || state.is((Block) ModBlocks.REB_CONSTRUCTION_BLOCK.get())
                || state.is((Block) ModBlocks.VEHICLE_STATION_BLOCK.get())
                || state.is((Block) ModBlocks.HAB_BLOCK.get());
    }

    public static String getStructureTeam(BlockEntity be) {
        if (be instanceof HubBlockEntity h) {
            return h.getTeam();
        } else if (be instanceof WallBlockEntity w) {
            return w.getTeam();
        } else if (be instanceof BarbedWireBlockEntity b) {
            return b.getTeam();
        } else if (be instanceof AGSConstructionBlockEntity a) {
            return a.getTeam();
        } else if (be instanceof M2ConstructionBlockEntity m) {
            return m.getTeam();
        } else if (be instanceof MortarConstructionBlockEntity mo) {
            return mo.getTeam();
        } else if (be instanceof TOWConstructionBlockEntity t) {
            return t.getTeam();
        } else if (be instanceof RebConstructionBlockEntity r) {
            return r.getTeam();
        } else {
            return be instanceof VehicleStationBlockEntity v ? v.getTeam() : "NEUTRAL";
        }
    }

    private void addCreativeProgressToBE(BlockEntity be, int multiplier) {
        if (be instanceof HubBlockEntity b) {
            b.addCreativeProgress(multiplier);
        } else if (be instanceof VehicleStationBlockEntity b) {
            b.addCreativeProgress(multiplier);
        } else if (be instanceof WallBlockEntity b) {
            b.addCreativeProgress(multiplier);
        } else if (be instanceof BarbedWireBlockEntity b) {
            b.addCreativeProgress(multiplier);
        } else if (be instanceof AGSConstructionBlockEntity b) {
            b.addCreativeProgress(multiplier);
        } else if (be instanceof M2ConstructionBlockEntity b) {
            b.addCreativeProgress(multiplier);
        } else if (be instanceof MortarConstructionBlockEntity b) {
            b.addCreativeProgress(multiplier);
        } else if (be instanceof TOWConstructionBlockEntity b) {
            b.addCreativeProgress(multiplier);
        } else if (be instanceof RebConstructionBlockEntity b) {
            b.addCreativeProgress(multiplier);
        }
    }

    public static boolean isConstructed(BlockState state) {
        if (state.is((Block) ModBlocks.CAMO_NET_BLOCK.get())) {
            return true;
        }
        if (state.hasProperty(WallBlock.CONSTRUCTED)) {
            return (Boolean) state.getValue(WallBlock.CONSTRUCTED);
        } else if (state.hasProperty(HubBlock.CONSTRUCTED)) {
            return (Boolean) state.getValue(HubBlock.CONSTRUCTED);
        } else if (state.hasProperty(VehicleStationBlock.CONSTRUCTED)) {
            return (Boolean) state.getValue(VehicleStationBlock.CONSTRUCTED);
        } else {
            return state.hasProperty(BarbedWireBlock.CONSTRUCTED)
                    ? (Boolean) state.getValue(BarbedWireBlock.CONSTRUCTED)
                    : false;
        }
    }

    /**
     * Постройка работает (спавн, пополнение, ремонт, урон колючки): достроена и разбор не снял первую стадию —
     * {@link com.pigeostudios.pwp.warfare.build.BuildStages#operational}. Стадию держит тик постройки.
     */
    public static boolean isOperational(BlockState state) {
        if (!isConstructed(state)) return false;
        for (net.minecraft.world.level.block.state.properties.Property<?> p : state.getProperties()) {
            if (p instanceof net.minecraft.world.level.block.state.properties.IntegerProperty ip
                    && "build_stage".equals(p.getName())) {
                return com.pigeostudios.pwp.warfare.build.BuildStages.operational(true, state.getValue(ip));
            }
        }
        return true; // без стадий (маскосеть) — целиком
    }

    private void addProgressToBE(BlockEntity be, Player player) {
        if (be instanceof HubBlockEntity b) {
            b.addProgress();
        } else if (be instanceof VehicleStationBlockEntity b) {
            b.addProgress();
        } else if (be instanceof WallBlockEntity b) {
            b.addProgress();
        } else if (be instanceof BarbedWireBlockEntity b) {
            b.addProgress();
        } else if (be instanceof AGSConstructionBlockEntity b) {
            b.addProgress();
        } else if (be instanceof M2ConstructionBlockEntity b) {
            b.addProgress();
        } else if (be instanceof MortarConstructionBlockEntity b) {
            b.addProgress();
        } else if (be instanceof TOWConstructionBlockEntity b) {
            b.addProgress();
        } else if (be instanceof RebConstructionBlockEntity b) {
            b.addProgress();
        }
    }

    /** Шаг разборки/подкопа (ЛКМ лопатой — ShovelService, раз в тик удержания). */
    /** Постройку начали разбирать, и разбор не закончен. */
    public static boolean isDismantling(BlockEntity be) {
        if (be instanceof WallBlockEntity b) return b.isDismantling();
        if (be instanceof BarbedWireBlockEntity b) return b.isDismantling();
        if (be instanceof HubBlockEntity b) return b.isDismantling() || b.isDamaged();
        if (be instanceof VehicleStationBlockEntity b) return b.isDismantling();
        return false;
    }

    /** Досыпать обратно частично разобранную постройку. */
    public static void undoDismantle(BlockEntity be, int amount) {
        if (be instanceof WallBlockEntity b) b.undoDismantle(amount);
        else if (be instanceof BarbedWireBlockEntity b) b.undoDismantle(amount);
        else if (be instanceof HubBlockEntity b) b.undoDismantle(amount);
        else if (be instanceof VehicleStationBlockEntity b) b.undoDismantle(amount);
    }

    public static void addDismantleProgressToBE(BlockEntity be, boolean isEnemy) {
        if (be instanceof WallBlockEntity b) {
            b.addDismantleProgress(isEnemy);
        } else if (be instanceof BarbedWireBlockEntity b) {
            b.addDismantleProgress(isEnemy);
        } else if (be instanceof HubBlockEntity b) {
            b.addDismantleProgress(isEnemy);
        } else if (be instanceof VehicleStationBlockEntity b) {
            b.addDismantleProgress(isEnemy);
        }
    }

    public static void addCreativeDismantleProgressToBE(BlockEntity be) {
        if (be instanceof WallBlockEntity b) {
            b.addCreativeDismantleProgress();
        } else if (be instanceof BarbedWireBlockEntity b) {
            b.addCreativeDismantleProgress();
        } else if (be instanceof HubBlockEntity b) {
            b.addCreativeDismantleProgress();
        } else if (be instanceof VehicleStationBlockEntity b) {
            b.addCreativeDismantleProgress();
        }
    }

    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return this.cache;
    }

    public void initializeClient(Consumer<IClientItemExtensions> consumer) {
        consumer.accept(ClientItemExtensions.ENTRENCHING_TOOL);
    }
}
