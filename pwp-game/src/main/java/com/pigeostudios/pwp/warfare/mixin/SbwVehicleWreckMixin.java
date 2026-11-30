package com.pigeostudios.pwp.warfare.mixin;

import com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity;
import com.pigeostudios.pwp.warfare.data.state.WarfareData;
import com.pigeostudios.pwp.warfare.data.state.WarfareKeys;
import com.pigeostudios.pwp.warfare.server.VehicleActionService;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

// Уничтоженная техника PWP не высыпает груз и лут обломков. Очищать нужно в самом destroy():
// при сильном ударе SBW в том же тике удаляет машину и высыпает инвентарь — серверный тик уже поздно.
// require=0: после обновления SBW проверить, что подбитая машина по-прежнему ничего не роняет.
@Mixin(VehicleEntity.class)
public abstract class SbwVehicleWreckMixin {
    @Inject(method = "destroy()V", at = @At("HEAD"), remap = false, require = 0)
    private void pwp$emptyCargo(CallbackInfo ci) {
        Entity self = (Entity) (Object) this;
        if (!self.level().isClientSide && WarfareData.of(self).contains(WarfareKeys.VEHICLE_TEAM)) {
            VehicleActionService.emptyCargo(self);
        }
    }

    @Inject(method = "generateWreckageLoot()V", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void pwp$noWreckageLoot(CallbackInfo ci) {
        if (WarfareData.of((Entity) (Object) this).contains(WarfareKeys.VEHICLE_TEAM)) ci.cancel();
    }
}
