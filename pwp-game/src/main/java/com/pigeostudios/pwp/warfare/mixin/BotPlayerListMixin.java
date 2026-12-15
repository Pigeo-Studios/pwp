package com.pigeostudios.pwp.warfare.mixin;

import com.pwp.api.bot.Bots;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Болванчики не оставляют следов: ни playerdata/статистики/достижений на диске, ни «зашёл/вышел» в чате. Заодно —
 * ванильный шум в чате всех ({@link com.pwp.api.chat.ChatNoise}: «зашёл/вышел», «получил достижение»).
 */
@Mixin(PlayerList.class)
public abstract class BotPlayerListMixin {
    @Inject(method = "save", at = @At("HEAD"), cancellable = true)
    private void pwp$dontSaveBots(ServerPlayer player, CallbackInfo ci) {
        if (Bots.isBot(player)) ci.cancel();
    }

    @Inject(
            method = "broadcastSystemMessage(Lnet/minecraft/network/chat/Component;Z)V",
            at = @At("HEAD"),
            cancellable = true)
    private void pwp$quietBots(Component message, boolean overlay, CallbackInfo ci) {
        if (Bots.quiet()) {
            ci.cancel();
            return;
        }
        if (message.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents t
                && com.pwp.api.chat.ChatNoise.dropBroadcast(t.getKey(), overlay)) {
            ci.cancel();
        }
    }
}
