package ru.lavafrai.uncomplicatedfpv.network;

import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent.Context;
import org.jetbrains.annotations.NotNull;

public final class OpenRadioScreenPacket {
    private final int shahedEntityId;
    private final int targetX;
    private final int targetY;
    private final int targetZ;
    private final int droneX;
    private final int droneY;
    private final int droneZ;

    public OpenRadioScreenPacket(
            int shahedEntityId, int targetX, int targetY, int targetZ, int droneX, int droneY, int droneZ) {
        this.shahedEntityId = shahedEntityId;
        this.targetX = targetX;
        this.targetY = targetY;
        this.targetZ = targetZ;
        this.droneX = droneX;
        this.droneY = droneY;
        this.droneZ = droneZ;
    }

    public OpenRadioScreenPacket(@NotNull FriendlyByteBuf buf) {
        this(buf.readInt(), buf.readInt(), buf.readInt(), buf.readInt(), buf.readInt(), buf.readInt(), buf.readInt());
    }

    public final void encode(@NotNull FriendlyByteBuf buf) {
        buf.writeInt(this.shahedEntityId);
        buf.writeInt(this.targetX);
        buf.writeInt(this.targetY);
        buf.writeInt(this.targetZ);
        buf.writeInt(this.droneX);
        buf.writeInt(this.droneY);
        buf.writeInt(this.droneZ);
    }

    public final void handle(@NotNull Supplier<Context> ctx) {
        Context context = ctx.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(
                Dist.CLIENT,
                () -> () -> ClientPacketHandler.handleOpenRadioScreen(
                        shahedEntityId, targetX, targetY, targetZ, droneX, droneY, droneZ)));
        context.setPacketHandled(true);
    }
}
