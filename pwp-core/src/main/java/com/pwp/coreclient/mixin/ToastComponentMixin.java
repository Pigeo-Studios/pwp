package com.pwp.coreclient.mixin;

import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.client.gui.components.toasts.Toast;
import net.minecraft.client.gui.components.toasts.ToastComponent;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Ванильный тост «Невозможно проверить сообщения чата» (сервер без secure chat — все серверы PWP) появлялся при каждом
 * входе в лобби и матч, вылезал за правый край и закрывал верх HUD — второй, «старый» вид уведомлений поверх
 * единой системы {@code UIToast}. Для PWP он бессмысленен: не показываем.
 *
 * <p>На сервере (лобби и матч) не показываем и ванильные тосты рецептов, достижений и обучения: в PWP их нет как
 * механики, а в меню K они закрывали главные кнопки (этап 5 беты, FINDINGS «тосты поверх главных кнопок»).
 */
@OnlyIn(Dist.CLIENT)
@Mixin(ToastComponent.class)
public abstract class ToastComponentMixin {
    @Inject(method = "addToast", at = @At("HEAD"), cancellable = true)
    private void pwp$dropUnsecureChatToast(Toast toast, CallbackInfo ci) {
        if (toast instanceof SystemToast st && st.getToken() == SystemToast.SystemToastIds.UNSECURE_SERVER_WARNING) {
            ci.cancel();
            return;
        }
        boolean vanillaNoise = toast instanceof net.minecraft.client.gui.components.toasts.RecipeToast
                || toast instanceof net.minecraft.client.gui.components.toasts.AdvancementToast
                || toast instanceof net.minecraft.client.gui.components.toasts.TutorialToast;
        if (vanillaNoise && net.minecraft.client.Minecraft.getInstance().getCurrentServer() != null) ci.cancel();
    }
}
