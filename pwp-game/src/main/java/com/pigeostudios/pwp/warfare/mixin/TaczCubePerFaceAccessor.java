package com.pigeostudios.pwp.warfare.mixin;

import com.tacz.guns.client.model.bedrock.BedrockCubePerFace;
import com.tacz.guns.client.model.bedrock.BedrockPolygon;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Грани кубика TaCZ с UV на каждую грань — по ним {@code TaczCubeTintMixin} узнаёт деревянные детали. */
@OnlyIn(Dist.CLIENT)
@Mixin(value = BedrockCubePerFace.class, remap = false)
public interface TaczCubePerFaceAccessor {
    @Accessor(value = "polygons", remap = false)
    BedrockPolygon[] pwp$polygons();
}
