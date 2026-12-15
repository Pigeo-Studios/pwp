package ru.lavafrai.uncomplicatedfpv.network;

import java.util.Optional;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.PacketDistributor.TargetPoint;
import net.minecraftforge.network.simple.SimpleChannel;
import org.jetbrains.annotations.NotNull;
import ru.lavafrai.uncomplicatedfpv.UncomplicatedFpv;

public final class ModNetworking {
    @NotNull
    public static final ModNetworking INSTANCE = new ModNetworking();

    @NotNull
    private static final String PROTOCOL_VERSION = "1";

    private static int packetId;

    @NotNull
    private static final SimpleChannel channel;

    private ModNetworking() {}

    private final int nextId() {
        return packetId++;
    }

    public static final void init() {
        channel.registerMessage(
                INSTANCE.nextId(),
                ExitDroneControlPacket.class,
                ExitDroneControlPacket.Companion::encode,
                ExitDroneControlPacket.Companion::decode,
                ExitDroneControlPacket.Companion::handle,
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
        channel.registerMessage(
                INSTANCE.nextId(),
                OpenRadioScreenPacket.class,
                OpenRadioScreenPacket::encode,
                OpenRadioScreenPacket::new,
                OpenRadioScreenPacket::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        channel.registerMessage(
                INSTANCE.nextId(),
                LaunchShahedPacket.class,
                LaunchShahedPacket::encode,
                LaunchShahedPacket::new,
                LaunchShahedPacket::handle,
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
        channel.registerMessage(
                INSTANCE.nextId(),
                StartShahedSoundPacket.class,
                StartShahedSoundPacket::encode,
                StartShahedSoundPacket::new,
                StartShahedSoundPacket::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        channel.registerMessage(
                INSTANCE.nextId(),
                StopShahedSoundPacket.class,
                StopShahedSoundPacket::encode,
                StopShahedSoundPacket::new,
                StopShahedSoundPacket::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
    }

    public static final void requestExitDroneControl() {
        channel.sendToServer(new ExitDroneControlPacket());
    }

    public static final <T> void sendToServer(@NotNull T packet) {
        channel.sendToServer(packet);
    }

    public static final <T> void sendToPlayer(@NotNull ServerPlayer player, @NotNull T packet) {
        channel.send(PacketDistributor.PLAYER.with(() -> ModNetworking.sendToPlayer$lambda$0(player)), packet);
    }

    public static final <T> void sendToAllNear(
            double x, double y, double z, double radius, @NotNull ResourceKey<Level> dimension, @NotNull T packet) {
        channel.send(
                PacketDistributor.NEAR.with(() -> ModNetworking.sendToAllNear$lambda$0(x, y, z, radius, dimension)),
                packet);
    }

    public static final <T> void sendToDimension(@NotNull ResourceKey<Level> dimension, @NotNull T packet) {
        channel.send(PacketDistributor.DIMENSION.with(() -> ModNetworking.sendToDimension$lambda$0(dimension)), packet);
    }

    public static final <T> void sendToAll(@NotNull T packet) {
        channel.send(PacketDistributor.ALL.noArg(), packet);
    }

    private static final String channel$lambda$0() {
        return "1";
    }

    private static final ServerPlayer sendToPlayer$lambda$0(ServerPlayer $player) {
        return $player;
    }

    private static final TargetPoint sendToAllNear$lambda$0(
            double $x, double $y, double $z, double $radius, ResourceKey $dimension) {
        return new TargetPoint($x, $y, $z, $radius, $dimension);
    }

    private static final ResourceKey sendToDimension$lambda$0(ResourceKey $dimension) {
        return $dimension;
    }

    static {
        SimpleChannel var10000 = NetworkRegistry.newSimpleChannel(
                UncomplicatedFpv.Companion.id("main"), ModNetworking::channel$lambda$0, "1"::equals, "1"::equals);
        channel = var10000;
    }
}
