package ru.lavafrai.uncomplicatedfpv.item;

import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Item.Properties;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.NotNull;
import ru.lavafrai.uncomplicatedfpv.entity.Shahed136Entity;
import ru.lavafrai.uncomplicatedfpv.registry.ModEntityTypes;

public final class Shahed136Item extends Item {
    public Shahed136Item(@NotNull Properties properties) {
        super(properties);
    }

    @NotNull
    @Override
    public InteractionResult useOn(@NotNull UseOnContext context) {
        Level level = context.getLevel();
        if (!level.isClientSide) {
            BlockPos pos = context.getClickedPos();
            Vec3 spawnPos = new Vec3(pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5);
            Object var10002 = ModEntityTypes.SHAHED136.get();
            var10002 = (EntityType) var10002;
            Shahed136Entity var6 = new Shahed136Entity((EntityType<? extends Shahed136Entity>) var10002, level);
            var6.setPos(spawnPos.x, spawnPos.y, spawnPos.z);
            Player var10000 = context.getPlayer();
            if (var10000 != null) {
                Player it = var10000;
                var6.setYRot(it.getYRot());
                var6.setOwnerUUID(it.getUUID());
            }

            level.addFreshEntity(var6);
            Player placer = context.getPlayer();
            boolean var13 = placer != null && !placer.getAbilities().instabuild;

            if (var13) {
                context.getItemInHand().shrink(1);
            }
        }

        InteractionResult var14 = InteractionResult.sidedSuccess(level.isClientSide);
        return var14;
    }
}
