package com.pigeostudios.pwp.warfare.mixin;

import com.pigeostudios.pwp.warfare.ammo.MagazineReload;
import com.tacz.guns.item.ModernKineticGunScriptAPI;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Магазины как в Squad: перезарядка TaCZ 1.2.0 берёт патроны через {@code consumeAmmoFromPlayer} — здесь решает
 * {@link MagazineReload}. {@code require = 0}: обновился TaCZ и метод переименован — перезарядка как у TaCZ (доливка),
 * игра работает; проверить после обновления TaCZ ({@code docs/rules/match.md}).
 */
@Mixin(value = ModernKineticGunScriptAPI.class, remap = false)
public abstract class TaczMagazineReloadMixin {
    @Inject(method = "consumeAmmoFromPlayer", at = @At("HEAD"), cancellable = true, require = 0)
    private void pwp$squadMagazines(int needed, CallbackInfoReturnable<Integer> cir) {
        if (MagazineReload.inner()) return;
        Integer taken = MagazineReload.consume((ModernKineticGunScriptAPI) (Object) this, needed);
        if (taken != null) cir.setReturnValue(taken);
    }
}
