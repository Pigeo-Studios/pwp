package com.pigeostudios.pwp.warfare.mixin;

import com.pigeostudios.pwp.warfare.client.FlashlightReach;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.Redirect;

// Луч фонаря (FlashlightReach) в рендере Open Lights: потолок maxRange клиента не режет длинный луч (bounded), слои
// луча уходят в шейдер с дальностью × RANGE и яркостью × POWER (beamLayer). Таргет строкой и @Pseudo: Open Lights
// необязателен. Обновил Open Lights — проверь bounded(LightDefinition, float) и в beamLayer один Math.min и один put.
@OnlyIn(Dist.CLIENT)
@Pseudo
@Mixin(targets = "com.cappleapple.openlights.client.render.OpenLightRenderer", remap = false)
public abstract class OpenLightsBeamReachMixin {
    @ModifyVariable(method = "bounded", at = @At("HEAD"), argsOnly = true, ordinal = 0, remap = false, require = 0)
    private static float pwp$reachCap(float max) {
        FlashlightReach.mark(FlashlightReach.CAP);
        return Math.max(max, FlashlightReach.MAX);
    }

    @Redirect(
            method = "beamLayer",
            at = @At(value = "INVOKE", target = "Ljava/lang/Math;min(FF)F"),
            remap = false,
            require = 0)
    private static float pwp$layerRange(float layerRange, float sourceRange) {
        FlashlightReach.mark(FlashlightReach.LAYER_RANGE);
        return Math.min(layerRange * FlashlightReach.RANGE, sourceRange);
    }

    @ModifyArg(
            method = "beamLayer",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lcom/cappleapple/openlights/client/render/OpenLightRenderer;"
                                    + "put([FILnet/minecraft/world/phys/Vec3;F)V"),
            index = 3,
            remap = false,
            require = 0)
    private static float pwp$layerPower(float intensity) {
        FlashlightReach.mark(FlashlightReach.LAYER_POWER);
        return intensity * FlashlightReach.POWER;
    }
}
