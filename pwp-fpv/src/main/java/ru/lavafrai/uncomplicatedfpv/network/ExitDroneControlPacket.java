package ru.lavafrai.uncomplicatedfpv.network;

import com.atsuishio.superbwarfare.entity.vehicle.DroneEntity;
import com.atsuishio.superbwarfare.init.ModItems;
import com.atsuishio.superbwarfare.tools.EntityFindUtil;
import java.util.Objects;
import java.util.function.Supplier;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraftforge.network.NetworkEvent.Context;
import org.jetbrains.annotations.NotNull;
import ru.lavafrai.uncomplicatedfpv.entity.AddonDroneEntity;

public final class ExitDroneControlPacket {
    @NotNull
    public static final ExitDroneControlPacket.Companion Companion = new ExitDroneControlPacket.Companion();

    public static final void encode(@NotNull ExitDroneControlPacket packet, @NotNull FriendlyByteBuf buf) {
        Companion.encode(packet, buf);
    }

    @NotNull
    public static final ExitDroneControlPacket decode(@NotNull FriendlyByteBuf buf) {
        return Companion.decode(buf);
    }

    public static final void handle(
            @NotNull ExitDroneControlPacket packet, @NotNull Supplier<Context> contextSupplier) {
        Companion.handle(packet, contextSupplier);
    }

    public static final class Companion {
        private Companion() {}

        public final void encode(@NotNull ExitDroneControlPacket packet, @NotNull FriendlyByteBuf buf) {}

        @NotNull
        public final ExitDroneControlPacket decode(@NotNull FriendlyByteBuf buf) {
            return new ExitDroneControlPacket();
        }

        public final void handle(@NotNull ExitDroneControlPacket packet, @NotNull Supplier<Context> contextSupplier) {
            Object var10000 = contextSupplier.get();
            Context context = (Context) var10000;
            context.enqueueWork(() -> ExitDroneControlPacket.Companion.handle$lambda$0(context));
            context.setPacketHandled(true);
        }

        private final void handlePacket(Context context) {
            ServerPlayer var10000 = context.getSender();
            if (var10000 != null) {
                ServerPlayer sender = var10000;
                ItemStack stack = sender.getMainHandItem();
                if (stack.is(ModItems.MONITOR.get())) {
                    CompoundTag tag = stack.getOrCreateTag();
                    if (tag.getBoolean("Linked") && tag.getBoolean("Using")) {
                        String droneId = tag.getString("LinkedDrone");
                        if (droneId.length() != 0 && !Objects.equals(droneId, "none")) {
                            Level var10 = sender.level();
                            DroneEntity var8 = EntityFindUtil.findDrone(var10, droneId);
                            AddonDroneEntity var11 = var8 instanceof AddonDroneEntity ? (AddonDroneEntity) var8 : null;
                            if ((var8 instanceof AddonDroneEntity ? (AddonDroneEntity) var8 : null) != null) {
                                AddonDroneEntity drone = var11;
                                String controllerId = drone.getEntityData().get(DroneEntity.CONTROLLER);
                                CharSequence var9 = controllerId;
                                if (var9 != null && var9.length() != 0 && !Objects.equals(controllerId, "undefined")) {
                                    if (Objects.equals(sender.getStringUUID(), controllerId)) {
                                        drone.endRemoteControl(sender);
                                        tag.putBoolean("Using", false);
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        private static final void handle$lambda$0(Context $context) {
            ExitDroneControlPacket.Companion.handlePacket($context);
        }
    }
}
