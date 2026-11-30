package com.pigeostudios.pwp.warfare.mixin;

import com.pigeostudios.pwp.warfare.client.hud.StaminaClient;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Пустая выносливость ({@link StaminaClient}): свой игрок не может включить бег вообще. Гасить бег в конце тика мало —
 * ванилла при зажатой клавише включает его снова в {@code aiStep} до движения, игрок бежит на полной скорости, а
 * анимация бега (руки TaCZ) мигает каждый тик. {@code LocalPlayer} {@code setSprinting} не переопределяет.
 */
@OnlyIn(Dist.CLIENT)
@Mixin(LivingEntity.class)
public abstract class SprintBlockMixin {
    @Inject(method = "setSprinting", at = @At("HEAD"), cancellable = true)
    private void pwp$blockSprint(boolean sprinting, CallbackInfo ci) {
        if (sprinting && StaminaClient.sprintBlocked() && (Object) this instanceof LocalPlayer) ci.cancel();
    }
}
