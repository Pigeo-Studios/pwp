package ru.lavafrai.uncomplicatedfpv.client.overlay;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraftforge.client.gui.overlay.ForgeGui;
import net.minecraftforge.client.gui.overlay.IGuiOverlay;
import org.jetbrains.annotations.NotNull;
import ru.lavafrai.uncomplicatedfpv.entity.FpvDroneEntity;

public final class DroneHudOverlay implements IGuiOverlay {
    @Override
    public void render(
            @NotNull ForgeGui gui,
            @NotNull GuiGraphics graphics,
            float partialTick,
            int screenWidth,
            int screenHeight) {
        this.renderContent(graphics, screenWidth, screenHeight, partialTick);
    }

    public final void renderContent(
            @NotNull GuiGraphics graphics, int screenWidth, int screenHeight, float partialTick) {
        DroneOverlayContext var10000 = DroneOverlayContext.Companion.current();
        if (var10000 != null) {
            DroneOverlayContext context = var10000;
            if (context.getDrone() instanceof FpvDroneEntity) {
                FpvTelemetryHudRenderer.INSTANCE.render(graphics, screenWidth, screenHeight, context, partialTick);
                DroneNoiseRenderer.INSTANCE.render(
                        graphics,
                        screenWidth,
                        screenHeight,
                        context.getNoiseIntensity(),
                        context.getSignalBlackoutIntensity());
                if (context.getSignalLost()) {
                    FpvTelemetryHudRenderer.INSTANCE.renderSignalLost(graphics, screenWidth, screenHeight);
                }

                DroneCameraFrameRenderer.INSTANCE.render(graphics, screenWidth, screenHeight);
                FeedLossEffect.capture(graphics, context.getDrone());
            }
        }
    }
}
