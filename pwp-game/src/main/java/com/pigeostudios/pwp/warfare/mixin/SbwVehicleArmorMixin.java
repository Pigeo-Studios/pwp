package com.pigeostudios.pwp.warfare.mixin;

import com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity;
import com.pigeostudios.pwp.warfare.director.DirectorService;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

// «Режиссёр»: неуязвимость машин сцены на время съёмки. SBW-машина не LivingEntity — событий урона Forge у неё нет,
// поэтому отказ — в самом hurt (SRG m_6469_: SBW в проде под SRG-именами). require=0: обновил SBW — проверь имя.
@Mixin(VehicleEntity.class)
public abstract class SbwVehicleArmorMixin {
    @Inject(
            method = "m_6469_(Lnet/minecraft/world/damagesource/DamageSource;F)Z",
            at = @At("HEAD"),
            cancellable = true,
            remap = false,
            require = 0)
    private void pwp$directorArmor(DamageSource source, float amount, CallbackInfoReturnable<Boolean> cir) {
        Entity self = (Entity) (Object) this;
        if (!self.level().isClientSide && DirectorService.protects(self)) cir.setReturnValue(false);
    }
}
