package ru.lavafrai.uncomplicatedfpv.network;

import java.util.UUID;
import java.util.function.Supplier;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.network.NetworkEvent.Context;
import org.jetbrains.annotations.NotNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import ru.lavafrai.uncomplicatedfpv.config.ServerConfig;
import ru.lavafrai.uncomplicatedfpv.entity.Shahed136Entity;
import ru.lavafrai.uncomplicatedfpv.item.RadioItem;
import ru.lavafrai.uncomplicatedfpv.registry.ModItems;

public final class LaunchShahedPacket {
    private static final Logger LOG = LoggerFactory.getLogger("uncomplicatedfpv");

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

    /**
     * Сервер сам проверяет запуск: пакет несёт только намерение. Запускает тот, кто держит пульт, привязанный к этому
     * Шахеду (привязка — касанием, ванильная дистанция взаимодействия), и он же поставил Шахед, если владелец известен.
     * Шахед — в пределах дальности связи пульта; цель — в границе мира и не дальше дальности Шахеда; скорость и высота —
     * в диапазоне конфига (клиент шлёт их уже зажатыми, иное — подделка, отбрасываем молча).
     */
    private static void handle$lambda$0(Context context, LaunchShahedPacket msg) {
        ServerPlayer player = context.getSender();
        if (player == null || !(player.level() instanceof ServerLevel level)) {
            return;
        }
        if (!player.isAlive() || player.isSpectator()) {
            return;
        }
        if (!(level.getEntity(msg.shahedEntityId) instanceof Shahed136Entity shahed) || shahed.isLaunched()) {
            return;
        }
        // Пульт в руке, привязанный именно к этому Шахеду
        if (!holdsLinkedRadio(player, shahed)) {
            deny(player, "item.uncomplicatedfpv.radio.not_linked");
            return;
        }
        UUID owner = shahed.getOwnerUUID();
        if (owner != null && !owner.equals(player.getUUID())) {
            deny(player, "item.uncomplicatedfpv.radio.not_owner");
            return;
        }
        double linkRange = ServerConfig.FPV_MAX_DISTANCE.get();
        if (player.distanceToSqr(shahed) > linkRange * linkRange) {
            deny(player, "item.uncomplicatedfpv.radio.too_far");
            return;
        }
        // Числа: клиент шлёт скорость в блоках за тик (км/ч / 72) и высоту, зажатые по конфигу; допуск на float
        float minSpeed = (float) (ServerConfig.SHAHED136_MIN_SPEED_KMH.get() / 72.0);
        float maxSpeed = (float) (ServerConfig.SHAHED136_MAX_SPEED_KMH.get() / 72.0);
        float minAlt = ServerConfig.SHAHED136_MIN_ALTITUDE.get().floatValue();
        float maxAlt = ServerConfig.SHAHED136_MAX_ALTITUDE.get().floatValue();
        if (!Float.isFinite(msg.speed)
                || !Float.isFinite(msg.altitude)
                || msg.speed < minSpeed - 0.01F
                || msg.speed > maxSpeed + 0.01F
                || msg.altitude < minAlt - 0.5F
                || msg.altitude > maxAlt + 0.5F) {
            LOG.debug(
                    "Шахед {}: отброшен запуск от {} — скорость {} / высота {} вне конфига",
                    shahed.getId(),
                    player.getGameProfile().getName(),
                    msg.speed,
                    msg.altitude);
            return;
        }
        // Цель: в границе мира и по высоте мира
        if (!level.getWorldBorder().isWithinBounds(msg.targetX, msg.targetZ)
                || msg.targetY < level.getMinBuildHeight()
                || msg.targetY > level.getMaxBuildHeight()) {
            deny(player, "item.uncomplicatedfpv.radio.target_out_of_world");
            return;
        }
        // Дальность Шахеда (клиент меряет от целых координат дрона — допуск 2 блока)
        double dx = msg.targetX - shahed.getX();
        double dy = msg.targetY - shahed.getY();
        double dz = msg.targetZ - shahed.getZ();
        double maxDist = ServerConfig.SHAHED136_MAX_DISTANCE.get() + 2.0;
        if (dx * dx + dy * dy + dz * dz > maxDist * maxDist) {
            deny(player, "item.uncomplicatedfpv.radio.target_too_far");
            return;
        }
        shahed.setTargetPos(msg.targetX, msg.targetY, msg.targetZ);
        shahed.setSetSpeed(Mth.clamp(msg.speed, minSpeed, maxSpeed));
        shahed.setSetAltitude(Mth.clamp(msg.altitude, minAlt, maxAlt));
        shahed.setEvasiveMode(msg.evasiveMode);
        shahed.launch();
        // PWP: оператор слышит и видит, что команда принята (раньше окно просто закрывалось)
        player.displayClientMessage(
                Component.translatable("item.uncomplicatedfpv.radio.launch_confirmed")
                        .withStyle(ChatFormatting.GREEN),
                true);
        player.playNotifySound(
                net.minecraft.sounds.SoundEvents.NOTE_BLOCK_BIT.get(),
                net.minecraft.sounds.SoundSource.PLAYERS,
                0.6F,
                1.6F);
    }

    /** В одной из рук пульт, привязанный к этому Шахеду (UUID в NBT пульта). */
    private static boolean holdsLinkedRadio(ServerPlayer player, Shahed136Entity shahed) {
        for (InteractionHand hand : InteractionHand.values()) {
            ItemStack stack = player.getItemInHand(hand);
            if (!stack.is(ModItems.RADIO.get())) {
                continue;
            }
            CompoundTag tag = stack.getTag();
            if (tag != null
                    && tag.getBoolean(RadioItem.TAG_LINKED)
                    && shahed.getStringUUID().equals(tag.getString(RadioItem.TAG_LINKED_SHAHED_UUID))) {
                return true;
            }
        }
        return false;
    }

    private static void deny(ServerPlayer player, String key) {
        player.displayClientMessage(Component.translatable(key).withStyle(ChatFormatting.RED), true);
    }
}
