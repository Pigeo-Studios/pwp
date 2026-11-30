package ru.lavafrai.uncomplicatedfpv.network;

import java.util.UUID;
import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent.Context;
import org.jetbrains.annotations.NotNull;

public final class StartShahedSoundPacket {
    @NotNull
    private final UUID shahedId;

    private final int entityId;
    private final double x;
    private final double y;
    private final double z;

    public StartShahedSoundPacket(@NotNull UUID shahedId, int entityId, double x, double y, double z) {
        super();
        this.shahedId = shahedId;
        this.entityId = entityId;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    public StartShahedSoundPacket(@NotNull FriendlyByteBuf buf) {
        this(buf.readUUID(), buf.readVarInt(), buf.readDouble(), buf.readDouble(), buf.readDouble());
    }

    public final void encode(@NotNull FriendlyByteBuf buf) {
        buf.writeUUID(this.shahedId);
        buf.writeVarInt(this.entityId);
        buf.writeDouble(this.x);
        buf.writeDouble(this.y);
        buf.writeDouble(this.z);
    }

    public final void handle(@NotNull Supplier<Context> ctx) {
        Context context = ctx.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(
                Dist.CLIENT, () -> () -> ClientPacketHandler.handleStartShahedSound(shahedId, entityId, x, y, z)));
        context.setPacketHandled(true);
    }
}
