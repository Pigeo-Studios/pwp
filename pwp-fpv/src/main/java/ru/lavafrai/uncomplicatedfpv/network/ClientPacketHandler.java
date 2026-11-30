package ru.lavafrai.uncomplicatedfpv.network;

import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.sounds.SoundSource;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.jetbrains.annotations.NotNull;
import ru.lavafrai.uncomplicatedfpv.UncomplicatedFpv;
import ru.lavafrai.uncomplicatedfpv.client.screen.RadioScreen;
import ru.lavafrai.uncomplicatedfpv.client.sound.ShahedSoundHandler;

@OnlyIn(Dist.CLIENT)
public final class ClientPacketHandler {
    @NotNull
    public static final ClientPacketHandler INSTANCE = new ClientPacketHandler();

    private ClientPacketHandler() {}

    public static final void handleOpenRadioScreen(
            int shahedEntityId, int targetX, int targetY, int targetZ, int droneX, int droneY, int droneZ) {
        Minecraft.getInstance()
                .execute(() -> ClientPacketHandler.handleOpenRadioScreen$lambda$0(
                        shahedEntityId, targetX, targetY, targetZ, droneX, droneY, droneZ));
    }

    public static final void handleStartShahedSound(
            @NotNull UUID shahedId, int entityId, double x, double y, double z) {
        Minecraft.getInstance()
                .execute(() -> ClientPacketHandler.handleStartShahedSound$lambda$0(shahedId, entityId, x, y, z));
    }

    public static final void handleStopShahedSound(@NotNull UUID shahedId) {
        Minecraft.getInstance().execute(() -> ClientPacketHandler.handleStopShahedSound$lambda$0(shahedId));
    }

    private static final void handleOpenRadioScreen$lambda$0(
            int $shahedEntityId, int $targetX, int $targetY, int $targetZ, int $droneX, int $droneY, int $droneZ) {
        Minecraft.getInstance()
                .setScreen(new RadioScreen($shahedEntityId, $targetX, $targetY, $targetZ, $droneX, $droneY, $droneZ));
    }

    private static final void handleStartShahedSound$lambda$0(
            UUID $shahedId, int $entityId, double $x, double $y, double $z) {
        ShahedSoundHandler.startFor($shahedId, $entityId, $x, $y, $z);
    }

    private static final void handleStopShahedSound$lambda$0(UUID $shahedId) {
        Minecraft mc = Minecraft.getInstance();
        ShahedSoundHandler.stopFor($shahedId);
        mc.getSoundManager().stop(UncomplicatedFpv.Companion.id("shahed136_start"), SoundSource.HOSTILE);
        mc.getSoundManager().stop(UncomplicatedFpv.Companion.id("shahed136_engine_end"), SoundSource.HOSTILE);
        mc.getSoundManager().stop(UncomplicatedFpv.Companion.id("shahed136_flyby"), SoundSource.HOSTILE);
    }
}
