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
 * Техника SBW/FCP видна на всей дальности, на которую её прислал сервер. Порог дальности по хитбоксу (×64 блока)
 * у машин срабатывал слишком рано — хитбокс маленький (части брони — свои OBB): MRAP пропадал за ~85 м, БТР и танк на
 * 200–300 м не рисовались вовсе — ни на «Стрельбище», ни в бою (проверка на стенде 05.12). Перехват — в ванильном
 * {@code Entity.shouldRender(x, y, z)}, а не в {@code shouldRenderAtSqrDistance}: FCP ({@code CamoVehicleBase})
 * переопределяет последний своим порогом, а {@code shouldRender} не переопределяет никто. Ростовая мишень SBW так уже
 * делает сама. Дальность остаётся ограничена отслеживанием сервера (view-distance матча), отсечение по кадру — как было.
 */
@OnlyIn(Dist.CLIENT)
@Mixin(Entity.class)
public abstract class VehicleRenderDistanceMixin {
    @Inject(method = "shouldRender(DDD)Z", at = @At("HEAD"), cancellable = true)
    private void pwp$vehicleFarRender(double x, double y, double z, CallbackInfoReturnable<Boolean> cir) {
        if ((Object) this instanceof VehicleEntity) cir.setReturnValue(true);
    }
}
