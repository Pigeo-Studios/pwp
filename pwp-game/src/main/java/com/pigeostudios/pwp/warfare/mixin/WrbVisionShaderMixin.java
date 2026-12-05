package com.pigeostudios.pwp.warfare.mixin;

import com.pigeostudios.pwp.warfare.util.NvgHelmets;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

// ПНВ-шлемы WRB-Armor (MIT) — модели прибора ПНВ PWP (NvgDevice), а не свои шейдеры: мод проверяет «ПНВ шлема
// активен» каждый кадр для каждого шлема — отвечаем «нет», картинку по профилю шлема рисует NvgPostEffect. Флаг
// NvgHelmets.wrbShaderSuppressed говорит клиенту PWP, что миксин встал: без него (обновили WRB, require = 0) в
// опущенных очках рисует мод, наш прибор молчит. Таргет строкой и @Pseudo: WRB необязателен.
@OnlyIn(Dist.CLIENT)
@Pseudo
@Mixin(targets = "ru.liko.warbornrenewed.client.shader.VisionShaderManager", remap = false)
public abstract class WrbVisionShaderMixin {
    @Inject(method = "isNightVisionActive", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void pwp$pwpDrawsNvg(CallbackInfoReturnable<Boolean> cir) {
        NvgHelmets.wrbShaderSuppressed = true;
        cir.setReturnValue(false);
    }
}
