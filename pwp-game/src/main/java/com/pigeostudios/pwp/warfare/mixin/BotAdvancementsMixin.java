package com.pigeostudios.pwp.warfare.mixin;

import com.pwp.api.bot.Bots;
import net.minecraft.advancements.Advancement;
import net.minecraft.server.PlayerAdvancements;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Болванчикам достижения не выдаются: иначе каждый объявляет их в чат всему серверу. */
@Mixin(PlayerAdvancements.class)
public abstract class BotAdvancementsMixin {
    @Inject(method = "award", at = @At("HEAD"), cancellable = true)
    private void pwp$noBotAdvancements(Advancement advancement, String criterion, CallbackInfoReturnable<Boolean> cir) {
        if (Bots.isBot(((PlayerAdvancementsAccessor) this).pwp$player())) cir.setReturnValue(false);
    }
}
