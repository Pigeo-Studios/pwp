package com.pigeostudios.pwp.warfare.mixin;

import com.atsuishio.superbwarfare.data.gun.GunData;
import com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity;
import com.atsuishio.superbwarfare.item.gun.special.RepairToolItem;
import com.atsuishio.superbwarfare.world.phys.EntityResult;
import com.pigeostudios.pwp.warfare.server.FieldRepairService;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

// Потолок полевого ремонта (FieldRepair, как в Squad): ключ SBW лечит машину через VehicleEntity.heal в
// onRayHitEntity — подменяем этот вызов. Имена — свои у SBW (не SRG). require=0: обновил SBW — проверь, что
// RepairToolItem.onRayHitEntity по-прежнему зовёт heal(F)V (javap), иначе потолка нет.
@Mixin(value = RepairToolItem.class, remap = false)
public abstract class SbwRepairToolCapMixin {
    @Redirect(
            method = "onRayHitEntity",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lcom/atsuishio/superbwarfare/entity/vehicle/base/VehicleEntity;heal(F)V"),
            remap = false,
            require = 0)
    private void pwp$fieldRepairCap(
            VehicleEntity vehicle,
            float amount,
            Entity shooter,
            ServerLevel level,
            GunData data,
            EntityResult result,
            Vec3 from,
            Vec3 to) {
        FieldRepairService.heal(vehicle, amount, shooter);
    }
}
