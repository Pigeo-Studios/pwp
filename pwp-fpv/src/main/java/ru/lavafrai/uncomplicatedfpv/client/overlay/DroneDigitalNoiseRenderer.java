package ru.lavafrai.uncomplicatedfpv.client.overlay;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.shaders.Uniform;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat.Mode;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.util.Mth;
import net.minecraftforge.client.event.RegisterShadersEvent;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import ru.lavafrai.uncomplicatedfpv.UncomplicatedFpv;

public final class DroneDigitalNoiseRenderer {
    @NotNull
    public static final DroneDigitalNoiseRenderer INSTANCE = new DroneDigitalNoiseRenderer();

    private static final int GL_FRAMEBUFFER = 36160;
    private static final int GL_READ_FRAMEBUFFER = 36008;
    private static final int GL_DRAW_FRAMEBUFFER = 36009;
    private static final int GL_COLOR_BUFFER_BIT = 16384;
    private static final int GL_NEAREST = 9728;

    @Nullable
    private static ShaderInstance shader;

    @Nullable
    private static TextureTarget sourceCopy;

    private DroneDigitalNoiseRenderer() {}

    public final void registerShader(@NotNull RegisterShadersEvent event) {
        try {
            event.registerShader(
                    new ShaderInstance(
                            event.getResourceProvider(),
                            UncomplicatedFpv.Companion.id("mavic_codec_glitch"),
                            DefaultVertexFormat.POSITION_TEX),
                    DroneDigitalNoiseRenderer::registerShader$lambda$0);
        } catch (java.io.IOException e) {
            org.slf4j.LoggerFactory.getLogger("uncomplicatedfpv").warn("Шейдер mavic_codec_glitch не загружен", e);
        }
    }

    public final void render(
            @NotNull GuiGraphics graphics,
            int screenWidth,
            int screenHeight,
            float intensity,
            float blackoutIntensity) {
        if (shader != null) {
            ShaderInstance loadedShader = shader;
            if (!(intensity <= 0.0F) || !(blackoutIntensity <= 0.0F)) {
                Minecraft mc = Minecraft.getInstance();
                RenderTarget mainTarget = mc.getMainRenderTarget();
                TextureTarget copyTarget = this.getSourceCopy(mainTarget);
                this.copyMainTarget(mainTarget, copyTarget);
                long gameTime = mc.level != null ? mc.level.getGameTime() : 0L;
                float signalLoss = Mth.clamp(intensity, 0.0F, 1.0F);
                float terminalLoss = Mth.clamp(blackoutIntensity, 0.0F, 1.0F);
                RenderSystem.disableDepthTest();
                RenderSystem.depthMask(false);
                RenderSystem.enableBlend();
                RenderSystem.defaultBlendFunc();
                RenderSystem.setShader(() -> DroneDigitalNoiseRenderer.render$lambda$0(loadedShader));
                RenderSystem.setShaderTexture(0, copyTarget.getColorTextureId());
                loadedShader.setSampler("Sampler0", copyTarget.getColorTextureId());
                Uniform var10000 = loadedShader.getUniform("ScreenSize");
                if (var10000 != null) {
                    var10000.set((float) mainTarget.viewWidth, (float) mainTarget.viewHeight);
                }

                var10000 = loadedShader.getUniform("Time");
                if (var10000 != null) {
                    var10000.set((float) (gameTime % 100000L));
                }

                var10000 = loadedShader.getUniform("Intensity");
                if (var10000 != null) {
                    var10000.set(signalLoss);
                }

                var10000 = loadedShader.getUniform("Blackout");
                if (var10000 != null) {
                    var10000.set(terminalLoss);
                }

                BufferBuilder builder = Tesselator.getInstance().getBuilder();
                builder.begin(Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
                builder.vertex(0.0, screenHeight, 0.0).uv(0.0F, 0.0F).endVertex();
                builder.vertex(screenWidth, screenHeight, 0.0).uv(1.0F, 0.0F).endVertex();
                builder.vertex(screenWidth, 0.0, 0.0).uv(1.0F, 1.0F).endVertex();
                builder.vertex(0.0, 0.0, 0.0).uv(0.0F, 1.0F).endVertex();
                BufferUploader.drawWithShader(builder.end());
                RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
                RenderSystem.depthMask(true);
                RenderSystem.disableBlend();
            }
        }
    }

    private final TextureTarget getSourceCopy(RenderTarget mainTarget) {
        TextureTarget current = sourceCopy;
        if (current != null && current.width == mainTarget.width && current.height == mainTarget.height) {
            return current;
        } else {
            if (current != null) {
                current.destroyBuffers();
            }

            TextureTarget replacement = new TextureTarget(mainTarget.width, mainTarget.height, false, Minecraft.ON_OSX);
            replacement.setFilterMode(9728);
            sourceCopy = replacement;
            return replacement;
        }
    }

    private final void copyMainTarget(RenderTarget mainTarget, RenderTarget copyTarget) {
        GlStateManager._glBindFramebuffer(36008, mainTarget.frameBufferId);
        GlStateManager._glBindFramebuffer(36009, copyTarget.frameBufferId);
        GlStateManager._glBlitFrameBuffer(
                0, 0, mainTarget.width, mainTarget.height, 0, 0, copyTarget.width, copyTarget.height, 16384, 9728);
        GlStateManager._glBindFramebuffer(36160, mainTarget.frameBufferId);
    }

    private static final void registerShader$lambda$0(ShaderInstance loadedShader) {
        shader = loadedShader;
    }

    private static final ShaderInstance render$lambda$0(ShaderInstance $loadedShader) {
        return $loadedShader;
    }
}
