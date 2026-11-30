package com.pigeostudios.pwp.warfare.mixin;

import com.pwp.api.bot.Bots;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.chunk.LevelChunk;
import org.apache.commons.lang3.mutable.MutableObject;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Пакеты чанков болванчикам не собираются: их всё равно выбрасывать, а сборка одного — сериализация всех блоков и
 * света (сотни на бота при появлении и телепорте). Сами чанки вокруг бота грузятся как вокруг игрока.
 */
@Mixin(ChunkMap.class)
public abstract class BotChunkSendMixin {
    @Inject(method = "playerLoadedChunk", at = @At("HEAD"), cancellable = true)
    private void pwp$skipBotChunks(ServerPlayer player, MutableObject<?> packet, LevelChunk chunk, CallbackInfo ci) {
        if (Bots.isBot(player)) ci.cancel();
    }
}
