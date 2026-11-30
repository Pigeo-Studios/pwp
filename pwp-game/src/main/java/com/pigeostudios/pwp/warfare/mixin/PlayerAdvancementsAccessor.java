package com.pigeostudios.pwp.warfare.mixin;

import net.minecraft.server.PlayerAdvancements;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Чьи это достижения ({@link BotAdvancementsMixin}). */
@Mixin(PlayerAdvancements.class)
public interface PlayerAdvancementsAccessor {
    @Accessor("player")
    ServerPlayer pwp$player();
}
