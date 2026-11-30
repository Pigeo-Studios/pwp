package ru.lavafrai.uncomplicatedfpv.client.overlay;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.NotNull;
import ru.lavafrai.uncomplicatedfpv.UncomplicatedFpv;

public final class DroneCameraFrameRenderer {
    @NotNull
    public static final DroneCameraFrameRenderer INSTANCE = new DroneCameraFrameRenderer();

    private static final int TEXTURE_WIDTH = 1920;
    private static final int TEXTURE_HEIGHT = 1080;

    @NotNull
    private static final ResourceLocation TV_FRAME_TEXTURE =
            UncomplicatedFpv.Companion.id("textures/overlay/tv_frame.png");

    private DroneCameraFrameRenderer() {}

    public final void render(@NotNull GuiGraphics graphics, int screenWidth, int screenHeight) {
        if (screenWidth > 0 && screenHeight > 0) {
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            graphics.setColor(1.0F, 1.0F, 1.0F, 1.0F);
            double scaleX = screenWidth / 1920.0;
            double scaleY = screenHeight / 1080.0;
            double scale = Math.max(scaleX, scaleY);
            int drawWidth = (int) (1920 * scale);
            int drawHeight = (int) (1080 * scale);
            int drawX = (screenWidth - drawWidth) / 2;
            int drawY = (screenHeight - drawHeight) / 2;
            graphics.blit(TV_FRAME_TEXTURE, drawX, drawY, drawWidth, drawHeight, 0.0F, 0.0F, 1920, 1080, 1920, 1080);
            RenderSystem.disableBlend();
        }
    }
}
