package ru.lavafrai.uncomplicatedfpv.network;

import java.util.UUID;
import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent.Context;
import org.jetbrains.annotations.NotNull;

public final class StopShahedSoundPacket {
    @NotNull
    private final UUID shahedId;

    public StopShahedSoundPacket(@NotNull UUID shahedId) {
        super();
        this.shahedId = shahedId;
    }

    public StopShahedSoundPacket(@NotNull FriendlyByteBuf buf) {
        this(buf.readUUID());
    }

    public final void encode(@NotNull FriendlyByteBuf buf) {
        buf.writeUUID(this.shahedId);
    }

    public final void handle(@NotNull Supplier<Context> ctx) {
        Context context = ctx.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(
                Dist.CLIENT, () -> () -> ClientPacketHandler.handleStopShahedSound(shahedId)));
        context.setPacketHandled(true);
    }
}
