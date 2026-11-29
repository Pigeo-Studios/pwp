package com.pigeostudios.pwp.warfare.client.hud;

import com.pigeostudios.pwp.warfare.build.FobSupply;
import com.pigeostudios.pwp.warfare.client.gui.ui.WHud;
import com.pigeostudios.pwp.warfare.client.gui.ui.WTheme;
import com.pigeostudios.pwp.warfare.client.gui.ui.WarfareIcon;
import com.pigeostudios.pwp.warfare.item.AmmoBagItem;
import com.pwp.coreclient.gui.theme.PWPTheme;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/** Мешок с патронами в руке — плашка «Мешок: N / 100» в правом стеке HUD. */
@OnlyIn(Dist.CLIENT)
public final class AmmoBagHud {
    private AmmoBagHud() {}

    public static void render(GuiGraphics g) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        var stack = mc.player.getMainHandItem();
        if (!(stack.getItem() instanceof AmmoBagItem)) stack = mc.player.getOffhandItem();
        if (!(stack.getItem() instanceof AmmoBagItem)) return;
        int pts = AmmoBagItem.points(stack);
        float frac = pts / (float) FobSupply.BAG_POINTS;
        WHud.stackPlate(
                g,
                PWPTheme.Fonts.display(),
                WHud.zones().bottomRightStack(),
                WarfareIcon.AMMO,
                Component.translatable("gui.pwpwarfare.hud.ammo_bag"),
                pts + " / " + FobSupply.BAG_POINTS,
                frac < 0.25F ? WTheme.HUD_DANGER : WTheme.HUD_VALUE,
                frac,
                PWPTheme.Colors.ACCENT,
                1F);
    }
}
