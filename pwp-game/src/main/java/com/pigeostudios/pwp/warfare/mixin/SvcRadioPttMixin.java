package com.pigeostudios.pwp.warfare.mixin;

import com.pigeostudios.pwp.warfare.client.RadioPtt;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

// Рация отряда/командиров (B/G) сама открывает микрофон Simple Voice Chat — вторую клавишу жать не надо.
// SVC читает свою клавишу PTT сырым состоянием GLFW (PTTKeyHandler.onKeyboardEvent), поэтому
// KeyMapping.setDown на его привязке ничего не даёт — подменяем ответ «PTT зажат».
// Вызывается из потока микрофона SVC: RadioPtt.active — volatile. Таргет строкой и @Pseudo:
// SVC необязателен, без него миксин не применится; require = 0 — после обновления SVC
// рация молча вернётся к «две клавиши», а не уронит клиент.
@OnlyIn(Dist.CLIENT)
@Pseudo
@Mixin(targets = "de.maxhenkel.voicechat.voice.client.PTTKeyHandler", remap = false)
public abstract class SvcRadioPttMixin {
    @Inject(method = "isPTTDown", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void pwp$radioPtt(CallbackInfoReturnable<Boolean> cir) {
        if (RadioPtt.active) cir.setReturnValue(true);
    }

    @Inject(method = "isAnyDown", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void pwp$radioAny(CallbackInfoReturnable<Boolean> cir) {
        if (RadioPtt.active) cir.setReturnValue(true);
    }
}
