package com.pigeostudios.pwp.warfare.client;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.pwp.api.match.layer.NvgDevice;
import com.pwp.api.util.LogOnce;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.PostPass;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Картинка ПНВ — пост-шейдер {@code pwpwarfare:nvg} поверх мира и рук (HUD рисуется после, чистым): усиление
 * имеющегося света, зелёный фосфор, зерно, круглая труба, дальность прибора по глубине мира, засветка от ярких
 * источников. Свои проходы вместо {@code GameRenderer.loadEffect}: эффект бинокля и ПНВ не вытесняют друг друга.
 *
 * <p>Глубину мира снимаем в {@code AFTER_LEVEL} ({@link #captureDepth}): к моменту HUD её уже стёрли руки. Шейдер не
 * загрузился (старый драйвер, шейдер-пак) — {@link #render} вернёт false, и {@link ClientLayerSky} рисует простой
 * зелёный фильтр.
 */
@OnlyIn(Dist.CLIENT)
final class NvgPostEffect {
    private static final Logger LOG = LoggerFactory.getLogger(NvgPostEffect.class);
    /** Как у {@code GameRenderer}: ближняя плоскость проекции мира. */
    private static final float NEAR = 0.05F;

    private static PostPass nvg;
    private static PostPass blit;
    private static TextureTarget swap;
    private static TextureTarget depth;
    private static int width = -1, height = -1;
    private static boolean failed;
    /** Глубина снята в этом кадре (до рук). */
    private static boolean depthFresh;

    private NvgPostEffect() {}

    /** {@code AFTER_LEVEL}: копия глубины мира — для дальности прибора. */
    static void captureDepth() {
        if (!ensure()) return;
        RenderTarget main = Minecraft.getInstance().getMainRenderTarget();
        try {
            depth.copyDepthFrom(main);
            depthFresh = true;
        } catch (RuntimeException e) {
            LogOnce.warn(LOG, "nvg-depth", "NVG depth copy failed", e);
        } finally {
            main.bindWrite(false);
        }
    }

    /**
     * Наложить ПНВ на кадр (до HUD).
     *
     * @param device прибор (трубы, фосфор, усиление, шум)
     * @param power 0..1 — прогрев трубки
     * @param slide 1 — очки опущены, 0 — подняты
     * @param range дальность прибора в блоках
     * @return false — шейдер недоступен, рисовать запасной фильтр
     */
    static boolean render(NvgDevice device, float power, float slide, float range) {
        if (!ensure()) return false;
        Minecraft mc = Minecraft.getInstance();
        RenderTarget main = mc.getMainRenderTarget();
        boolean depthTest = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        boolean blend = GL11.glIsEnabled(GL11.GL_BLEND);
        try {
            var fx = nvg.getEffect();
            fx.safeGetUniform("Power").set(power);
            fx.safeGetUniform("Slide").set(slide);
            fx.safeGetUniform("Gain").set(device.gain);
            fx.safeGetUniform("Tubes").set((float) device.tubes);
            fx.safeGetUniform("Phosphor").set(device.phosphor);
            fx.safeGetUniform("Noise").set(device.noise);
            fx.safeGetUniform("TubeRadius").set(device.tubeRadius);
            fx.safeGetUniform("Cover").set(device.cover);
            fx.safeGetUniform("Range").set(range);
            fx.safeGetUniform("Near").set(NEAR);
            fx.safeGetUniform("Far").set(mc.gameRenderer.getDepthFar());
            fx.safeGetUniform("DepthOk").set(depthFresh ? 1F : 0F);
            float time = (Util.getMillis() % 600_000L) / 1000F;
            RenderSystem.disableBlend();
            RenderSystem.disableDepthTest();
            RenderSystem.resetTextureMatrix();
            nvg.process(time);
            blit.process(time);
            return true;
        } catch (RuntimeException e) {
            fail(e);
            return false;
        } finally {
            depthFresh = false;
            main.bindWrite(true);
            if (depthTest) RenderSystem.enableDepthTest();
            if (blend) RenderSystem.enableBlend();
        }
    }

    /** Проходы и буферы под размер кадра; false — шейдер недоступен. */
    private static boolean ensure() {
        if (failed) return false;
        Minecraft mc = Minecraft.getInstance();
        RenderTarget main = mc.getMainRenderTarget();
        if (nvg != null && main.width == width && main.height == height) return true;
        try {
            close();
            width = main.width;
            height = main.height;
            swap = new TextureTarget(width, height, false, Minecraft.ON_OSX);
            depth = new TextureTarget(width, height, true, Minecraft.ON_OSX);
            if (main.isStencilEnabled()) depth.enableStencil();
            Matrix4f ortho = new Matrix4f().setOrtho(0F, width, 0F, height, 0.1F, 1000F);
            nvg = new PostPass(mc.getResourceManager(), "pwpwarfare:nvg", main, swap);
            nvg.addAuxAsset("DepthSampler", depth::getDepthTextureId, width, height);
            nvg.setOrthoMatrix(ortho);
            blit = new PostPass(mc.getResourceManager(), "blit", swap, main);
            blit.setOrthoMatrix(ortho);
            return true;
        } catch (Exception | LinkageError e) {
            fail(e);
            return false;
        }
    }

    private static void fail(Throwable e) {
        failed = true;
        close();
        LogOnce.warn(LOG, "nvg-shader", "NVG shader unavailable, using plain tint", e);
    }

    private static void close() {
        if (nvg != null) nvg.close();
        if (blit != null) blit.close();
        if (swap != null) swap.destroyBuffers();
        if (depth != null) depth.destroyBuffers();
        nvg = blit = null;
        swap = depth = null;
        width = height = -1;
    }
}
