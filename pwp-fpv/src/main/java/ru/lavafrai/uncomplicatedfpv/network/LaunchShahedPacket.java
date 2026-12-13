package ru.lavafrai.uncomplicatedfpv.network;

import java.util.function.Supplier;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraftforge.network.NetworkEvent.Context;
import org.jetbrains.annotations.NotNull;
import ru.lavafrai.uncomplicatedfpv.config.ServerConfig;
import ru.lavafrai.uncomplicatedfpv.entity.Shahed136Entity;
import ru.lavafrai.uncomplicatedfpv.item.RadioItem;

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
                    // PWP (проверка безопасности 13.12): пуск — только с рации, связанной с этим Шахедом, и с
                    // числами в пределах настроек; раньше любой игрок пускал любой (в том числе вражеский) куда угодно
                    if (!shahed.isLaunched() && holdsLinkedRadio(player, shahed) && this$0.withinLimits(shahed)) {
                        shahed.setTargetPos(this$0.targetX, this$0.targetY, this$0.targetZ);
                        shahed.setSetSpeed(this$0.clampedSpeed());
                        shahed.setSetAltitude(this$0.clampedAltitude());
                        shahed.setEvasiveMode(this$0.evasiveMode);
                        shahed.launch();
                    }
                }
            }
        }
    }

    /** В одной из рук — рация PWP, связанная именно с этим Шахедом (связь ставит сервер в {@code RadioItem}). */
    private static boolean holdsLinkedRadio(ServerPlayer player, Shahed136Entity shahed) {
        for (InteractionHand hand : InteractionHand.values()) {
            ItemStack stack = player.getItemInHand(hand);
            if (!(stack.getItem() instanceof RadioItem)) continue;
            CompoundTag tag = stack.getTag();
            if (tag != null
                    && tag.getBoolean(RadioItem.TAG_LINKED)
                    && shahed.getStringUUID().equals(tag.getString(RadioItem.TAG_LINKED_SHAHED_UUID))) {
                return true;
            }
        }
        return false;
    }

    /** Конечные числа и цель не дальше {@code max_distance} от Шахеда (как проверяет экран рации). */
    private boolean withinLimits(Shahed136Entity shahed) {
        if (!Float.isFinite(this.speed) || !Float.isFinite(this.altitude)) return false;
        double dx = this.targetX - shahed.getX();
        double dz = this.targetZ - shahed.getZ();
        double max = ServerConfig.SHAHED136_MAX_DISTANCE.get();
        return dx * dx + dz * dz <= max * max;
    }

    /** Скорость в блоках за тик (экран шлёт км/ч / 72) — в пределах настроек. */
    private float clampedSpeed() {
        float min = (float) (ServerConfig.SHAHED136_MIN_SPEED_KMH.get() / 72.0);
        float max = (float) (ServerConfig.SHAHED136_MAX_SPEED_KMH.get() / 72.0);
        return Mth.clamp(this.speed, min, max);
    }

    private float clampedAltitude() {
        return Mth.clamp(
                this.altitude, (float) ServerConfig.SHAHED136_MIN_ALTITUDE.get().doubleValue(), (float)
                        ServerConfig.SHAHED136_MAX_ALTITUDE.get().doubleValue());
    }
}
