package com.pigeostudios.pwp.warfare.mixin;

import com.tacz.guns.client.model.bedrock.BedrockCubeBox;
import com.tacz.guns.client.model.bedrock.BedrockPolygon;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Грани кубика TaCZ (UV) — по ним {@code TaczCubeTintMixin} узнаёт деревянные детали. */
@OnlyIn(Dist.CLIENT)
@Mixin(value = BedrockCubeBox.class, remap = false)
public interface TaczCubeBoxAccessor {
    @Accessor(value = "polygons", remap = false)
    BedrockPolygon[] pwp$polygons();
}
