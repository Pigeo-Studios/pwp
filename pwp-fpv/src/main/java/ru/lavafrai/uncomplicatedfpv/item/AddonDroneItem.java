package ru.lavafrai.uncomplicatedfpv.item;

import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.stats.Stats;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Item.Properties;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.ClipContext.Fluid;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult.Type;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import ru.lavafrai.uncomplicatedfpv.entity.AddonDroneEntity;

public final class AddonDroneItem extends Item {
    @NotNull
    public static final AddonDroneItem.Companion Companion = new AddonDroneItem.Companion();

    @NotNull
    private final Supplier<? extends AddonDroneItem.EntityTypeAccessor> entityTypeSupplier;

    @Nullable
    private final Consumer<AddonDroneEntity> loadout;

    public AddonDroneItem(
            @NotNull Properties properties,
            @NotNull Supplier<? extends AddonDroneItem.EntityTypeAccessor> entityTypeSupplier,
            @Nullable Consumer<AddonDroneEntity> loadout) {
        super(properties);
        this.entityTypeSupplier = entityTypeSupplier;
        this.loadout = loadout;
    }

    @NotNull
    @Override
    public InteractionResult useOn(@NotNull UseOnContext context) {
        Level level = context.getLevel();
        if (!(level instanceof ServerLevel)) {
            return InteractionResult.SUCCESS;
        } else {
            ItemStack stack = context.getItemInHand();
            BlockPos clickedPos = context.getClickedPos();
            Direction face = context.getClickedFace();
            BlockState state = ((ServerLevel) level).getBlockState(clickedPos);
            BlockPos placePos =
                    state.getCollisionShape(level, clickedPos).isEmpty() ? clickedPos : clickedPos.relative(face);
            AddonDroneItem.EntityTypeAccessor var10000 = this.entityTypeSupplier.get();
            ServerLevel var10001 = (ServerLevel) level;
            Player var10003 = context.getPlayer();
            Entity entity = var10000.spawn(
                    var10001,
                    stack,
                    var10003,
                    placePos,
                    MobSpawnType.SPAWN_EGG,
                    true,
                    !Objects.equals(clickedPos, placePos) && face == Direction.UP);
            if (entity != null) {
                stack.shrink(1);
                ((ServerLevel) level).gameEvent(context.getPlayer(), GameEvent.ENTITY_PLACE, clickedPos);
                this.applyLoadout(entity);
            }

            return InteractionResult.CONSUME;
        }
    }

    @NotNull
    @Override
    public InteractionResultHolder<ItemStack> use(
            @NotNull Level level, @NotNull Player player, @NotNull InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        BlockHitResult hitResult = Item.getPlayerPOVHitResult(level, player, Fluid.SOURCE_ONLY);
        if (hitResult.getType() != Type.BLOCK) {
            InteractionResultHolder var14 = InteractionResultHolder.pass(stack);
            return var14;
        } else if (!(level instanceof ServerLevel)) {
            InteractionResultHolder var13 = InteractionResultHolder.success(stack);
            return var13;
        } else {
            BlockPos pos = hitResult.getBlockPos();
            if (!(((ServerLevel) level).getBlockState(pos).getBlock() instanceof LiquidBlock)) {
                InteractionResultHolder var12 = InteractionResultHolder.pass(stack);
                return var12;
            } else if (((ServerLevel) level).mayInteract(player, pos)
                    && player.mayUseItemAt(pos, hitResult.getDirection(), stack)) {
                AddonDroneItem.EntityTypeAccessor var8 = this.entityTypeSupplier.get();
                ServerLevel var10001 = (ServerLevel) level;
                Entity var9 = var8.spawn(var10001, stack, player, pos, MobSpawnType.SPAWN_EGG, false, false);
                if (var9 == null) {
                    InteractionResultHolder var11 = InteractionResultHolder.pass(stack);
                    return var11;
                } else {
                    Entity entity = var9;
                    this.applyLoadout(entity);
                    if (!player.getAbilities().instabuild) {
                        stack.shrink(1);
                    }

                    player.awardStat(Stats.ITEM_USED.get(this));
                    level.gameEvent(player, GameEvent.ENTITY_PLACE, entity.position());
                    InteractionResultHolder var10 = InteractionResultHolder.consume(stack);
                    return var10;
                }
            } else {
                InteractionResultHolder var10000 = InteractionResultHolder.fail(stack);
                return var10000;
            }
        }
    }

    private final void applyLoadout(Entity entity) {
        if (entity instanceof AddonDroneEntity) {
            if (this.loadout != null) {
                this.loadout.accept((AddonDroneEntity) entity);
            } else {
                ((AddonDroneEntity) entity).applySpawnLoadout();
            }
        }
    }

    @NotNull
    public static final AddonDroneItem.EntityTypeAccessor fromType(
            @NotNull Supplier<? extends EntityType<? extends AddonDroneEntity>> typeSupplier) {
        return Companion.fromType(typeSupplier);
    }

    public static final class Companion {
        private Companion() {}

        @NotNull
        public final AddonDroneItem.EntityTypeAccessor fromType(
                @NotNull Supplier<? extends EntityType<? extends AddonDroneEntity>> typeSupplier) {
            return (a0, a1, a2, a3, a4, a5, a6) ->
                    AddonDroneItem.Companion.fromType$lambda$0(typeSupplier, a0, a1, a2, a3, a4, a5, a6);
        }

        private static final Entity fromType$lambda$0(
                Supplier $typeSupplier,
                ServerLevel level,
                ItemStack stack,
                Player player,
                BlockPos pos,
                MobSpawnType spawnType,
                boolean alignPosition,
                boolean waterPlace) {
            return ((EntityType) $typeSupplier.get())
                    .spawn(level, stack, player, pos, spawnType, alignPosition, waterPlace);
        }
    }

    public interface EntityTypeAccessor {
        @Nullable
        Entity spawn(
                @NotNull ServerLevel var1,
                @NotNull ItemStack var2,
                @Nullable Player var3,
                @NotNull BlockPos var4,
                @NotNull MobSpawnType var5,
                boolean var6,
                boolean var7);
    }
}
