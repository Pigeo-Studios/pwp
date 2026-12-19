package ru.lavafrai.uncomplicatedfpv.item;

import java.util.Objects;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.gameevent.GameEvent;
import org.jetbrains.annotations.NotNull;
import ru.lavafrai.uncomplicatedfpv.entity.DroneRelayEntity;
import ru.lavafrai.uncomplicatedfpv.registry.ModEntityTypes;

/** Ретранслятор связи дронов (PWP) — ставится как РЭБ; команда — того, кто поставил. В матче PWP — только стройкой. */
public final class DroneRelayItem extends Item {
    public DroneRelayItem(@NotNull Properties properties) {
        super(properties);
    }

    @NotNull
    @Override
    public InteractionResult useOn(@NotNull UseOnContext context) {
        Level level = context.getLevel();
        if (!(level instanceof ServerLevel server)) return InteractionResult.SUCCESS;
        ItemStack stack = context.getItemInHand();
        BlockPos clickedPos = context.getClickedPos();
        Direction face = context.getClickedFace();
        BlockPos placePos = server.getBlockState(clickedPos)
                        .getCollisionShape(level, clickedPos)
                        .isEmpty()
                ? clickedPos
                : clickedPos.relative(face);
        Player player = context.getPlayer();
        DroneRelayEntity relay = ModEntityTypes.DRONE_RELAY
                .get()
                .spawn(
                        server,
                        stack,
                        player,
                        placePos,
                        MobSpawnType.SPAWN_EGG,
                        true,
                        !Objects.equals(clickedPos, placePos) && face == Direction.UP);
        if (relay != null) {
            relay.claimFor(player);
            if (player != null) relay.setYRot(player.getYRot() + 180.0F);
            stack.shrink(1);
            server.gameEvent(player, GameEvent.ENTITY_PLACE, clickedPos);
        }
        return InteractionResult.CONSUME;
    }
}
