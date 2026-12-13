package com.pwp.coreclient.mixin;

import com.pwp.coreclient.ui.hud.ChatPanel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Чат «лентой» ({@link ChatPanel}): подложка каждой строки ванильного чата — первая {@code fill} в {@code render} —
 * не чёрная, а тон панели PWP с прозрачностью «закрыт / открыт». Полоса канала — вторая {@code fill} (метка строки,
 * её цвет даёт {@code ClientChat.tag}) — остаётся ванильной.
 */
@OnlyIn(Dist.CLIENT)
@Mixin(ChatComponent.class)
public abstract class ChatComponentStyleMixin {
    @Redirect(
            method = "render(Lnet/minecraft/client/gui/GuiGraphics;III)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphics;fill(IIIII)V", ordinal = 0))
    private void pwp$panel(GuiGraphics g, int x1, int y1, int x2, int y2, int color) {
        Minecraft mc = Minecraft.getInstance();
        int c = ChatPanel.lineBackground(
                color, mc.options.textBackgroundOpacity().get(), mc.screen instanceof ChatScreen);
        if (c != 0) g.fill(x1, y1, x2, y2, c);
    }
}
