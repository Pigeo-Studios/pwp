package com.pigeostudios.pwp.warfare.mixin;

import com.pigeostudios.pwp.warfare.client.ClientLayerSky;
import net.minecraft.world.level.Level;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

// True Darkness (grondag, форк Qsmium под Forge 1.20.1, LGPL-3.0) делает ночь без луны чёрной: свет неба в лайтмапе
// ~0, в кадре нули — ПНВ нечего усиливать. Пока трубка перед глазом, говорим моду «здесь не темно» (isDark → false,
// мод сам выключает затемнение на этот кадр): прибор видит обычную лунную ночь и усиливает её, а глаз вне трубы
// закрывает корпус прибора (NvgPostEffect, Cover). Таргет строкой и @Pseudo: мод только на клиенте и необязателен.
@OnlyIn(Dist.CLIENT)
@Pseudo
@Mixin(targets = "grondag.darkness.Darkness", remap = false)
public abstract class TrueDarknessNvgMixin {
    @Inject(method = "isDark", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void pwp$nvgSeesMoonlight(Level level, CallbackInfoReturnable<Boolean> cir) {
        if (ClientLayerSky.nvgTubeDown()) cir.setReturnValue(false);
    }
}
