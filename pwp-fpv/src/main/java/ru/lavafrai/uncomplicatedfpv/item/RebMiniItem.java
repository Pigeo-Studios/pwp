package ru.lavafrai.uncomplicatedfpv.item;

import java.util.Objects;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Item.Properties;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gameevent.GameEvent;
import org.jetbrains.annotations.NotNull;
import ru.lavafrai.uncomplicatedfpv.entity.RebMiniEntity;
import ru.lavafrai.uncomplicatedfpv.registry.ModEntityTypes;

public final class RebMiniItem extends Item {
    public RebMiniItem(@NotNull Properties properties) {
        super(properties);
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
            Entity var9 = ModEntityTypes.REB_MINI
                    .get()
                    .spawn(
                            (ServerLevel) level,
                            stack,
                            context.getPlayer(),
                            placePos,
                            MobSpawnType.SPAWN_EGG,
                            true,
                            !Objects.equals(clickedPos, placePos) && face == Direction.UP);
            RebMiniEntity entity = var9 instanceof RebMiniEntity ? (RebMiniEntity) var9 : null;
            if (entity != null) {
                Player var10000 = context.getPlayer();
                if (var10000 != null) {
                    Player it = var10000;
                    entity.setYRot(it.getYRot() + 180.0F);
                }

                stack.shrink(1);
                ((ServerLevel) level).gameEvent(context.getPlayer(), GameEvent.ENTITY_PLACE, clickedPos);
            }

            return InteractionResult.CONSUME;
        }
    }
}
