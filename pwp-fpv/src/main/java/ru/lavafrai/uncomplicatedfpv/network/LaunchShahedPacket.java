package ru.lavafrai.uncomplicatedfpv.network;

import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraftforge.network.NetworkEvent.Context;
import org.jetbrains.annotations.NotNull;
import ru.lavafrai.uncomplicatedfpv.entity.Shahed136Entity;

public final class LaunchShahedPacket {
    private final int shahedEntityId;
    private final int targetX;
    private final int targetY;
    private final int targetZ;
    private final float speed;
    private final float altitude;
    private final boolean evasiveMode;

    public LaunchShahedPacket(
            int shahedEntityId,
            int targetX,
            int targetY,
            int targetZ,
            float speed,
            float altitude,
            boolean evasiveMode) {
        this.shahedEntityId = shahedEntityId;
        this.targetX = targetX;
        this.targetY = targetY;
        this.targetZ = targetZ;
        this.speed = speed;
        this.altitude = altitude;
        this.evasiveMode = evasiveMode;
    }

    public LaunchShahedPacket(@NotNull FriendlyByteBuf buf) {
        this(
                buf.readInt(),
                buf.readInt(),
                buf.readInt(),
                buf.readInt(),
                buf.readFloat(),
                buf.readFloat(),
                buf.readBoolean());
    }

    public final void encode(@NotNull FriendlyByteBuf buf) {
        buf.writeInt(this.shahedEntityId);
        buf.writeInt(this.targetX);
        buf.writeInt(this.targetY);
        buf.writeInt(this.targetZ);
        buf.writeFloat(this.speed);
        buf.writeFloat(this.altitude);
        buf.writeBoolean(this.evasiveMode);
    }

    public final void handle(@NotNull Supplier<Context> ctx) {
        Object var10000 = ctx.get();
        Context context = (Context) var10000;
        context.enqueueWork(() -> LaunchShahedPacket.handle$lambda$0(context, this));
        context.setPacketHandled(true);
    }

    private static final void handle$lambda$0(Context $context, LaunchShahedPacket this$0) {
        ServerPlayer var10000 = $context.getSender();
        if (var10000 != null) {
            ServerPlayer player = var10000;
            Level var5 = player.level();
            ServerLevel var7 = var5 instanceof ServerLevel ? (ServerLevel) var5 : null;
            if ((var5 instanceof ServerLevel ? (ServerLevel) var5 : null) != null) {
                ServerLevel level = var7;
                Entity var6 = level.getEntity(this$0.shahedEntityId);
                Shahed136Entity var8 = var6 instanceof Shahed136Entity ? (Shahed136Entity) var6 : null;
                if ((var6 instanceof Shahed136Entity ? (Shahed136Entity) var6 : null) != null) {
                    Shahed136Entity shahed = var8;
                    if (!shahed.isLaunched()) {
                        shahed.setTargetPos(this$0.targetX, this$0.targetY, this$0.targetZ);
                        shahed.setSetSpeed(this$0.speed);
                        shahed.setSetAltitude(this$0.altitude);
                        shahed.setEvasiveMode(this$0.evasiveMode);
                        shahed.launch();
                    }
                }
            }
        }
    }
}
