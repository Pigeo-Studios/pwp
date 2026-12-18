package com.pigeostudios.pwp.warfare.mixin;

import com.pigeostudios.pwp.warfare.server.EnemyHealthMask;
import net.minecraft.network.protocol.Packet;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Единая точка на vanilla: каждый пакет игроку проходит здесь, метаданные чужого игрока уходят врагу без настоящего
 * HP ({@link EnemyHealthMask}). Ванильный трекинг рассылает их всем вокруг без учёта команды.
 */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class EnemyHealthMaskMixin {
    @ModifyVariable(
            method = "send(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketSendListener;)V",
            at = @At("HEAD"),
            argsOnly = true)
    private Packet<?> pwp$maskEnemyHealth(Packet<?> packet) {
        return EnemyHealthMask.filter(((ServerGamePacketListenerImpl) (Object) this).player, packet);
    }
}
