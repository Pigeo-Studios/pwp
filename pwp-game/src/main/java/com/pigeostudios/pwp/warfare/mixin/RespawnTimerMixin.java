package com.pigeostudios.pwp.warfare.mixin;

import com.pigeostudios.pwp.warfare.network.PacketRespawnRequest;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Таймер возрождения на сервере и для ванильной команды «возродиться» (её шлёт деплой после
 * {@code PacketRespawnRequest}): изменённый клиент не может прислать её раньше срока и встать на базе сразу.
 * Правило — {@link PacketRespawnRequest#respawnBlocked}. Инжект после проверки потока — на серверном потоке.
 */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class RespawnTimerMixin {
    @Inject(
            method = "handleClientCommand",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/network/protocol/PacketUtils;ensureRunningOnSameThread(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketListener;Lnet/minecraft/server/level/ServerLevel;)V",
                            shift = At.Shift.AFTER),
            cancellable = true)
    private void pwp$respawnTimer(ServerboundClientCommandPacket packet, CallbackInfo ci) {
        if (packet.getAction() != ServerboundClientCommandPacket.Action.PERFORM_RESPAWN) return;
        var player = ((ServerGamePacketListenerImpl) (Object) this).player;
        if (player != null && PacketRespawnRequest.respawnBlocked(player)) ci.cancel();
    }
}
