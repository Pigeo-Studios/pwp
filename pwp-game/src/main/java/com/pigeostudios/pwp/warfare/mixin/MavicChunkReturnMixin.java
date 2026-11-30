package com.pigeostudios.pwp.warfare.mixin;

import com.pigeostudios.pwp.warfare.vehicles.DroneViewChunks;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

// Выход из камеры дрона (аддон sbw_mavic_extender): он выбрасывал у клиента ВСЕ чанки, что слал вокруг дрона, —
// вместе с теми, что вокруг самого оператора, — и тут же слал весь квадрат дальности заново: мир пропадал и
// грузился снова. Здесь чанки оператора не выбрасываются, а заново уходят только те, что клиент правда потерял.
// Чужой мод без compileOnly: цель по имени, remap=false; имена методов — его собственные.
@Pseudo
@Mixin(targets = "com.norwood.mavic.DroneChunkStreamer", remap = false)
public class MavicChunkReturnMixin {

    // Ключ — сам объект игрока: перезашёл или возродился — запись уходит вместе со старым.
    @Unique
    private static final Map<ServerPlayer, DroneViewChunks> pwpwarfare$views = new WeakHashMap<>();

    @Inject(method = "setCenter", at = @At("HEAD"), remap = false)
    private static void pwpwarfare$trackCenter(ServerPlayer player, int x, int z, CallbackInfo ci) {
        pwpwarfare$views
                .computeIfAbsent(player, ignored -> new DroneViewChunks())
                .center(x, z);
    }

    @Inject(method = "forget", at = @At("HEAD"), cancellable = true, remap = false)
    private static void pwpwarfare$keepOperatorChunks(ServerPlayer player, int x, int z, CallbackInfo ci) {
        ChunkPos at = player.chunkPosition();
        int viewDistance = player.server.getPlayerList().getViewDistance();
        if (DroneViewChunks.isOperatorChunk(x, z, at.x, at.z, viewDistance)) {
            ci.cancel();
        }
    }

    @Inject(method = "resendSquare", at = @At("HEAD"), cancellable = true, remap = false)
    private void pwpwarfare$resendLostOnly(
            ServerPlayer player, ServerLevel level, ChunkPos center, int radius, CallbackInfoReturnable<Integer> cir) {
        DroneViewChunks view = pwpwarfare$views.remove(player);
        if (view == null) return;
        int viewDistance = player.server.getPlayerList().getViewDistance();
        int reach = DroneViewChunks.operatorRadius(radius);
        int sent = 0;
        for (int x = center.x - reach; x <= center.x + reach; x++) {
            for (int z = center.z - reach; z <= center.z + reach; z++) {
                if (view.kept(x, z, viewDistance)) continue;
                LevelChunk chunk = level.getChunkSource().getChunkNow(x, z);
                if (chunk == null) continue;
                player.connection.send(
                        new ClientboundLevelChunkWithLightPacket(chunk, level.getLightEngine(), null, null));
                sent++;
            }
        }
        cir.setReturnValue(sent);
    }
}
