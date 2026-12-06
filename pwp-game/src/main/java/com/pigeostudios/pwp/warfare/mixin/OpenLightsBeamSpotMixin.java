package com.pigeostudios.pwp.warfare.mixin;

import com.pigeostudios.pwp.warfare.client.FlashlightReach;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

// Луч фонаря (FlashlightReach): дальность источника BeamLights.spot = max(дальности слоёв) × RANGE. Таргет строкой и
// @Pseudo: Open Lights необязателен. Обновил Open Lights — проверь BeamLights.spot (один Math.max).
@OnlyIn(Dist.CLIENT)
@Pseudo
@Mixin(targets = "com.cappleapple.openlights.api.client.BeamLights", remap = false)
public abstract class OpenLightsBeamSpotMixin {
    @Redirect(
            method = "spot",
            at = @At(value = "INVOKE", target = "Ljava/lang/Math;max(FF)F"),
            remap = false,
            require = 0)
    private static float pwp$longerSpot(float a, float b) {
        FlashlightReach.mark(FlashlightReach.SPOT);
        return Math.max(a, b) * FlashlightReach.RANGE;
    }
}
