package com.pigeostudios.pwp.warfare.item;

import com.pigeostudios.pwp.warfare.block.AmmoBagBlock;
import com.pigeostudios.pwp.warfare.build.FobSupply;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;

/**
 * Мешок с патронами в инвентаре: остаток очков виден в подсказке (раньше подобранный мешок выглядел полным, сколько бы
 * из него ни взяли). В руке остаток показывает HUD ({@code AmmoBagHud}).
 */
public class AmmoBagItem extends BlockItem {
    public AmmoBagItem(Block block, Properties props) {
        super(block, props);
    }

    /** Очки в мешке: из тега (подобранный), иначе полный. */
    public static int points(ItemStack stack) {
        return stack.getTag() != null && stack.getTag().contains(AmmoBagBlock.ITEM_POINTS)
                ? stack.getTag().getInt(AmmoBagBlock.ITEM_POINTS)
                : FobSupply.BAG_POINTS;
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level, List<Component> tip, TooltipFlag flag) {
        super.appendHoverText(stack, level, tip, flag);
        tip.add(Component.translatable("item.pwpwarfare.ammo_bag.points", points(stack), FobSupply.BAG_POINTS)
                .withStyle(ChatFormatting.GOLD));
    }
}
