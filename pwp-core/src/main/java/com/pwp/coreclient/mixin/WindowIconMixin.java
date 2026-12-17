package com.pwp.coreclient.mixin;

import com.pwp.coreclient.window.WindowIcon;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Заголовок «PWP» и иконка окна — после создания окна в конструкторе Minecraft; вся работа — в {@link WindowIcon}. */
@Mixin(Minecraft.class)
public class WindowIconMixin {

    @Inject(method = "<init>", at = @At("TAIL"))
    private void pwp_setCustomWindow(CallbackInfo ci) {
        WindowIcon.apply(((Minecraft) (Object) this).getWindow().getWindow());
    }
}
