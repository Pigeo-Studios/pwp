package com.pigeostudios.pwp.warfare.mixin;

import com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Техника SBW/FCP видна на всей дальности, на которую её прислал сервер. Ванильный {@code
 * shouldRenderAtSqrDistance} режет сущность по размеру её хитбокса (×64 блока), а у машин SBW хитбокс маленький (части
 * брони — свои OBB): MRAP пропадал уже за ~85 м, танк на 200 м не рисовался вовсе — ни на «Стрельбище», ни в бою
 * (проверка на стенде 05.12). Ростовая мишень SBW так уже делает сама ({@code TargetEntity} → всегда true). Дальность
 * остаётся ограничена отслеживанием сервера (view-distance матча).
 */
@OnlyIn(Dist.CLIENT)
@Mixin(Entity.class)
public abstract class VehicleRenderDistanceMixin {
    @Inject(method = "shouldRenderAtSqrDistance", at = @At("HEAD"), cancellable = true)
    private void pwp$vehicleFarRender(double sqrDist, CallbackInfoReturnable<Boolean> cir) {
        if ((Object) this instanceof VehicleEntity) cir.setReturnValue(true);
    }
}
