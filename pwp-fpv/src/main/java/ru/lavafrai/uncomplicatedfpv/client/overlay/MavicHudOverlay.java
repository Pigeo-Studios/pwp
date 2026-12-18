package ru.lavafrai.uncomplicatedfpv.client.overlay;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraftforge.client.gui.overlay.ForgeGui;
import net.minecraftforge.client.gui.overlay.IGuiOverlay;
import org.jetbrains.annotations.NotNull;
import ru.lavafrai.uncomplicatedfpv.entity.AddonDroneEntity;
import ru.lavafrai.uncomplicatedfpv.entity.MavicDroneNoDropEntity;
import ru.lavafrai.uncomplicatedfpv.entity.MavicDroneWithDropEntity;

public final class MavicHudOverlay implements IGuiOverlay {
    @Override
    public void render(
            @NotNull ForgeGui gui,
            @NotNull GuiGraphics graphics,
            float partialTick,
            int screenWidth,
            int screenHeight) {
        this.renderContent(graphics, screenWidth, screenHeight);
    }

    public final void renderContent(@NotNull GuiGraphics graphics, int screenWidth, int screenHeight) {
        DroneOverlayContext var10000 = DroneOverlayContext.Companion.current();
        if (var10000 != null) {
            DroneOverlayContext context = var10000;
            AddonDroneEntity drone = context.getDrone();
            if (drone instanceof MavicDroneWithDropEntity || drone instanceof MavicDroneNoDropEntity) {
                MavicTelemetryHudRenderer.INSTANCE.render(graphics, screenWidth, screenHeight, context);
                DroneDigitalNoiseRenderer.INSTANCE.render(
                        graphics,
                        screenWidth,
                        screenHeight,
                        context.getNoiseIntensity(),
                        context.getSignalBlackoutIntensity());
                FeedLossEffect.capture(graphics, drone);
            }
        }
    }
}
