package com.pigeostudios.pwp.warfare.mixin;

import com.pigeostudios.pwp.warfare.client.GunFinishRender;
import com.pwp.api.cosmetics.GunFinish;
import com.tacz.guns.client.model.bedrock.BedrockCubeBox;
import com.tacz.guns.client.model.bedrock.BedrockCubePerFace;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Отделки стволов по объёму модели: TaCZ рисует модель кубиками, {@code compile(pose, consumer, light, overlay, r, g,
 * b, a)}. Пока рисуется ствол с отделкой, цвет вершин кубика даёт {@link GunFinishRender#tint} (разметка по
 * материалам, узор в системе модели), светящиеся кубики ★ — полная яркость. Вне ствола с отделкой ничего не
 * меняется. {@code require = 0}: обновился TaCZ — отделка просто не красит кубики.
 */
@OnlyIn(Dist.CLIENT)
@Mixin(
        value = {BedrockCubeBox.class, BedrockCubePerFace.class},
        remap = false)
public abstract class TaczCubeTintMixin {
    private static final int FULL_BRIGHT = 0xF000F0;

    private GunFinish.CubeTint pwp$tint() {
        if (GunFinishRender.current() == null) return null;
        GunFinishRender.tintHookSeen();
        Object self = this;
        if (self instanceof BedrockCubeBox b)
            return GunFinishRender.tint(self, b.minX, b.minY, b.minZ, b.maxX, b.maxY, b.maxZ);
        if (self instanceof BedrockCubePerFace b)
            return GunFinishRender.tint(self, b.minX, b.minY, b.minZ, b.maxX, b.maxY, b.maxZ);
        return null;
    }

    @ModifyVariable(method = "compile", at = @At("HEAD"), ordinal = 0, argsOnly = true, require = 0)
    private float pwp$red(float r) {
        GunFinish.CubeTint t = pwp$tint();
        return t == null ? r : r * t.r();
    }

    @ModifyVariable(method = "compile", at = @At("HEAD"), ordinal = 1, argsOnly = true, require = 0)
    private float pwp$green(float g) {
        GunFinish.CubeTint t = pwp$tint();
        return t == null ? g : g * t.g();
    }

    @ModifyVariable(method = "compile", at = @At("HEAD"), ordinal = 2, argsOnly = true, require = 0)
    private float pwp$blue(float b) {
        GunFinish.CubeTint t = pwp$tint();
        return t == null ? b : b * t.b();
    }

    @ModifyVariable(method = "compile", at = @At("HEAD"), ordinal = 0, argsOnly = true, require = 0)
    private int pwp$light(int light) {
        GunFinish.CubeTint t = pwp$tint();
        return t != null && t.glow() ? FULL_BRIGHT : light;
    }
}
