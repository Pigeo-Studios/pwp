package com.pwp.coreclient.mixin;

import com.pwp.coreclient.chat.ChatInputHooks;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Строка ввода чата шириной с чат, а не чёрной полосой во весь экран ({@code ChatPanel.inputRight}): первая
 * {@code fill} в {@code ChatScreen.render} — фон поля. Плашку и полосу канала рисует {@link ChatInputHooks}.
 */
@OnlyIn(Dist.CLIENT)
@Mixin(ChatScreen.class)
public abstract class ChatScreenStyleMixin {
    @Redirect(
            method = "render(Lnet/minecraft/client/gui/GuiGraphics;IIF)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphics;fill(IIIII)V", ordinal = 0))
    private void pwp$inputBar(GuiGraphics g, int x1, int y1, int x2, int y2, int color) {
        ChatScreen self = (ChatScreen) (Object) this;
        g.fill(x1, y1, ChatInputHooks.inputRight(self.width), y2, ChatInputHooks.inputBackground());
    }
}
