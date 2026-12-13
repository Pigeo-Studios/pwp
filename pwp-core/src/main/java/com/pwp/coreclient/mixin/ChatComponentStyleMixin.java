package com.pwp.coreclient.mixin;

import com.pwp.coreclient.chat.ChatLook;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Чат «лентой» ({@link ChatLook}): в {@code ChatComponent.render} первая {@code fill} — подложка строки (тон панели
 * PWP, скруглённые углы), вторая — полоса метки строки (канал, 3 px). В конце кадра — подсказка над панелью.
 */
@OnlyIn(Dist.CLIENT)
@Mixin(ChatComponent.class)
public abstract class ChatComponentStyleMixin {
    @Inject(method = "render(Lnet/minecraft/client/gui/GuiGraphics;III)V", at = @At("HEAD"))
    private void pwp$begin(GuiGraphics g, int tick, int mx, int my, CallbackInfo ci) {
        ChatLook.begin();
    }

    @Redirect(
            method = "render(Lnet/minecraft/client/gui/GuiGraphics;III)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphics;fill(IIIII)V", ordinal = 0))
    private void pwp$panel(GuiGraphics g, int x1, int y1, int x2, int y2, int color) {
        ChatLook.line(g, x1, y1, x2, y2, color);
    }

    @Redirect(
            method = "render(Lnet/minecraft/client/gui/GuiGraphics;III)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphics;fill(IIIII)V", ordinal = 1))
    private void pwp$stripe(GuiGraphics g, int x1, int y1, int x2, int y2, int color) {
        ChatLook.stripe(g, x1, y1, x2, y2, color);
    }

    @Inject(method = "render(Lnet/minecraft/client/gui/GuiGraphics;III)V", at = @At("TAIL"))
    private void pwp$end(GuiGraphics g, int tick, int mx, int my, CallbackInfo ci) {
        ChatLook.end(g);
    }
}
