package com.pigeostudios.pwp.warfare.mixin;

import com.pigeostudios.pwp.warfare.client.ClientLayerSky;
import com.pigeostudios.pwp.warfare.client.NightDarkness;
import net.minecraft.world.level.Level;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

// True Darkness (grondag, форк Qsmium под Forge 1.20.1, LGPL-3.0) затемняет карту света до нуля: кадр ночью чёрный,
// фонарям Open Lights и ПНВ нечего усиливать. Тьму ночного слоя теперь делает NightDarkness — после фонарей, —
// поэтому моду говорим «здесь не темно» (isDark → false, мод сам выключает затемнение). Остаётся он только там, где
// NightDarkness не работает (шейдер-пак, ошибка шейдера), и не в трубке ПНВ. Таргет строкой и @Pseudo: мод
// необязателен, у игроков его можно не ставить.
@OnlyIn(Dist.CLIENT)
@Pseudo
@Mixin(targets = "grondag.darkness.Darkness", remap = false)
public abstract class TrueDarknessOffMixin {
    @Inject(method = "isDark", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void pwp$notDark(Level level, CallbackInfoReturnable<Boolean> cir) {
        // ночь отложена (NightShelf) — и его тьмы нет
        if (com.pwp.api.match.layer.NightShelf.SHELVED || ClientLayerSky.nvgTubeDown() || NightDarkness.handlesNight())
            cir.setReturnValue(false);
    }
}
