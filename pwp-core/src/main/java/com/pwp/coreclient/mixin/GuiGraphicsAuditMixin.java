package com.pwp.coreclient.mixin;

import com.pwp.coreclient.ui.UIAudit;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.FormattedCharSequence;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Проверка наложений и срезов (UI_DESIGN_SYSTEM, часть III): каждый текст, нарисованный через {@code GuiGraphics}
 * (кит, экраны, ванильные виджеты), попадает в запись кадра {@link UIAudit}. Две конечные перегрузки {@code drawString}
 * — остальные (Component, без тени, по центру) зовут их. В обычной игре — одна проверка {@code static final}.
 */
@OnlyIn(Dist.CLIENT)
@Mixin(GuiGraphics.class)
public abstract class GuiGraphicsAuditMixin {
    @Inject(method = "drawString(Lnet/minecraft/client/gui/Font;Ljava/lang/String;IIIZ)I", at = @At("HEAD"))
    private void pwp$auditString(
            Font font, String text, int x, int y, int color, boolean shadow, CallbackInfoReturnable<Integer> cir) {
        if (UIAudit.ON && UIAudit.active()) UIAudit.text((GuiGraphics) (Object) this, font, text, x, y);
    }

    @Inject(
            method = "drawString(Lnet/minecraft/client/gui/Font;Lnet/minecraft/util/FormattedCharSequence;IIIZ)I",
            at = @At("HEAD"))
    private void pwp$auditSequence(
            Font font,
            FormattedCharSequence text,
            int x,
            int y,
            int color,
            boolean shadow,
            CallbackInfoReturnable<Integer> cir) {
        if (UIAudit.ON && UIAudit.active()) UIAudit.text((GuiGraphics) (Object) this, font, text, x, y);
    }
}
