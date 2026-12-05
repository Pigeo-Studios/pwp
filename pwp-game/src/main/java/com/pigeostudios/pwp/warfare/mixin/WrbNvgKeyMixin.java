package com.pigeostudios.pwp.warfare.mixin;

import com.pigeostudios.pwp.warfare.client.ClientLayerSky;
import com.pigeostudios.pwp.warfare.util.NvgHelmets;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

// Клавиша ПНВ мода WRB-Armor (MIT) сама опускала очки на клиенте и слала серверу «опустил» без проверок. В ПНВ-шлеме
// она теперь — тот же запрос, что наша клавиша N: право по слою решает сервер (LayerSkyService), он же двигает
// очки (NBT nvg_down — их видят другие игроки) и играет щелчок. Прочие шлемы мода (тепловизоры, если появятся) —
// как у мода. @Pseudo, require = 0: обновили WRB — клавиша мода снова своя, сервер поправит очки по слою.
@OnlyIn(Dist.CLIENT)
@Pseudo
@Mixin(targets = "ru.liko.warbornrenewed.client.NVGToggleHandler", remap = false)
public abstract class WrbNvgKeyMixin {
    @Inject(method = "handleVisionToggle", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void pwp$serverDecides(Player player, CallbackInfo ci) {
        if (NvgHelmets.worn(player).isEmpty()) return;
        ClientLayerSky.requestToggle();
        ci.cancel();
    }
}
