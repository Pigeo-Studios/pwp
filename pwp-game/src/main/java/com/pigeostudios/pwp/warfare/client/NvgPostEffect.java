package com.pigeostudios.pwp.warfare.client;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.pigeostudios.pwp.warfare.client.hud.RenderedFov;
import com.pwp.api.match.layer.NvgDevice;
import com.pwp.api.util.LogOnce;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.EffectInstance;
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
 * <p>Экспозиция с памятью — проход {@code pwpwarfare:nvg_exposure} в буфер 1×1, который читает свой прошлый кадр
 * (два буфера по очереди): ослепление от вспышки и «отход» трубки ~1,5 с, пелена в освещённых помещениях. Всё на
 * видеокарте, без чтения пикселей на процессор.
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
    /** Экспозиция: пишет в A (читает B) и наоборот. */
    private static PostPass exposureToA;

    private static PostPass exposureToB;
    private static TextureTarget exposureA;
    private static TextureTarget exposureB;
    /** Этот кадр экспозиция пишется в A. */
    private static boolean writeA;
    /** ПНВ только что включили — экспозиция начинает с текущей сцены. */
    private static boolean resetExposure = true;

    private static long lastFrameNanos;
    /** Строк в сетке источников ореола ({@code nvg_pool.fsh}: блок не больше 12×12 текселей маски — до 4K). */
    private static final int SOURCE_ROWS = 48;
    /**
     * Маска источников света: 1/4 кадра (high-pass + максимум) и сетка {@link #SOURCE_ROWS} строк (центр и размер
     * источника в ячейке) — для ореола.
     */
    private static PostPass sourcePass;

    private static PostPass poolPass;
    private static TextureTarget sourceQ;
    private static TextureTarget sourceS;
    /** Широкое свечение: сетка источников, размытая гауссом в три масштаба (по горизонтали → A, по вертикали → B). */
    private static PostPass glowH;

    private static PostPass glowV;
    private static TextureTarget glowA;
    private static TextureTarget glowB;
    private static TextureTarget swap;
    private static TextureTarget depth;
    private static int width = -1, height = -1;
    private static boolean failed;
    /** Глубина снята в этом кадре (до рук). */
    private static boolean depthFresh;

    private NvgPostEffect() {}

    /** ПНВ включили: трубка начинает «с нуля» (без памяти прошлого включения). */
    static void resetExposure() {
        resetExposure = true;
    }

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
            fx.safeGetUniform("Soft").set(device.soft);
            fx.safeGetUniform("Seed").set(device.ordinal() + 1F);
            camera(fx, mc);
            NvgLights.prepare();
            NvgLights.apply(fx);
            float time = (Util.getMillis() % 600_000L) / 1000F;
            long now = System.nanoTime();
            float dt = lastFrameNanos == 0L ? 0.016F : Math.min(0.1F, Math.max(0F, (now - lastFrameNanos) / 1e9F));
            lastFrameNanos = now;
            PostPass exposure = writeA ? exposureToA : exposureToB;
            exposure.getEffect().safeGetUniform("Dt").set(dt);
            NvgLights.apply(exposure.getEffect());
            exposure.getEffect().safeGetUniform("Near").set(NEAR);
            exposure.getEffect().safeGetUniform("Far").set(mc.gameRenderer.getDepthFar());
            exposure.getEffect().safeGetUniform("DepthOk").set(depthFresh ? 1F : 0F);
            exposure.getEffect().safeGetUniform("Reset").set(resetExposure ? 1F : 0F);
            // маска источников: силуэты светящихся блоков по глубине (точка мира внутри куба блока)
            var src = sourcePass.getEffect();
            NvgLights.apply(src);
            camera(src, mc);
            src.safeGetUniform("Near").set(NEAR);
            src.safeGetUniform("Far").set(mc.gameRenderer.getDepthFar());
            src.safeGetUniform("DepthOk").set(depthFresh ? 1F : 0F);
            resetExposure = false;
            RenderSystem.disableBlend();
            RenderSystem.disableDepthTest();
            RenderSystem.resetTextureMatrix();
            exposure.process(time);
            sourcePass.process(time);
            poolPass.process(time);
            glowH.process(time);
            glowV.process(time);
            nvg.process(time);
            writeA = !writeA;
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

    /**
     * Камера и небо для звёзд: шейдер восстанавливает направление луча по повороту и FOV кадра, чтобы звёзды стояли
     * на небе, а не ехали за взглядом. Звёзды — по яркости звёзд мира, дождь их гасит.
     */
    private static void camera(EffectInstance fx, Minecraft mc) {
        var cam = mc.gameRenderer.getMainCamera();
        fx.safeGetUniform("CamYaw").set((float) Math.toRadians(cam.getYRot()));
        fx.safeGetUniform("CamPitch").set((float) Math.toRadians(cam.getXRot()));
        fx.safeGetUniform("TanHalfFov").set((float) Math.tan(Math.toRadians(RenderedFov.get() / 2.0)));
        float stars = 0F;
        if (mc.level != null) {
            float pt = mc.getFrameTime();
            stars = mc.level.getStarBrightness(pt) * (1F - mc.level.getRainLevel(pt));
        }
        fx.safeGetUniform("Stars").set(Math.max(0F, Math.min(1F, stars * 2F)));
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
            exposureA = new TextureTarget(1, 1, false, Minecraft.ON_OSX);
            exposureB = new TextureTarget(1, 1, false, Minecraft.ON_OSX);
            Matrix4f one = new Matrix4f().setOrtho(0F, 1F, 0F, 1F, 0.1F, 1000F);
            exposureToA = new PostPass(mc.getResourceManager(), "pwpwarfare:nvg_exposure", main, exposureA);
            exposureToA.addAuxAsset("PrevSampler", exposureB::getColorTextureId, 1, 1);
            exposureToA.addAuxAsset("DepthSampler", depth::getDepthTextureId, width, height);
            exposureToA.setOrthoMatrix(one);
            exposureToB = new PostPass(mc.getResourceManager(), "pwpwarfare:nvg_exposure", main, exposureB);
            exposureToB.addAuxAsset("PrevSampler", exposureA::getColorTextureId, 1, 1);
            exposureToB.addAuxAsset("DepthSampler", depth::getDepthTextureId, width, height);
            exposureToB.setOrthoMatrix(one);
            resetExposure = true;
            int qw = Math.max(1, width / 4), qh = Math.max(1, height / 4);
            // сетка источников — 48 строк при любом разрешении (тексель ~2 % высоты, диск ореола — 2,8 %)
            int sh = Math.min(SOURCE_ROWS, qh), sw = Math.max(1, Math.round(sh * (float) width / height));
            sourceQ = new TextureTarget(qw, qh, false, Minecraft.ON_OSX);
            sourceS = new TextureTarget(sw, sh, false, Minecraft.ON_OSX);
            sourceS.setFilterMode(GL11.GL_LINEAR);
            sourcePass = new PostPass(mc.getResourceManager(), "pwpwarfare:nvg_source", main, sourceQ);
            sourcePass.addAuxAsset("DepthSampler", depth::getDepthTextureId, width, height);
            sourcePass.setOrthoMatrix(new Matrix4f().setOrtho(0F, qw, 0F, qh, 0.1F, 1000F));
            poolPass = new PostPass(mc.getResourceManager(), "pwpwarfare:nvg_pool", sourceQ, sourceS);
            poolPass.setOrthoMatrix(new Matrix4f().setOrtho(0F, sw, 0F, sh, 0.1F, 1000F));
            glowA = new TextureTarget(sw, sh, false, Minecraft.ON_OSX);
            glowB = new TextureTarget(sw, sh, false, Minecraft.ON_OSX);
            glowB.setFilterMode(GL11.GL_LINEAR);
            Matrix4f grid = new Matrix4f().setOrtho(0F, sw, 0F, sh, 0.1F, 1000F);
            glowH = new PostPass(mc.getResourceManager(), "pwpwarfare:nvg_glow", sourceS, glowA);
            glowH.getEffect().safeGetUniform("Dir").set(1F, 0F);
            glowH.getEffect().safeGetUniform("First").set(1F);
            glowH.setOrthoMatrix(grid);
            glowV = new PostPass(mc.getResourceManager(), "pwpwarfare:nvg_glow", glowA, glowB);
            glowV.getEffect().safeGetUniform("Dir").set(0F, 1F);
            glowV.getEffect().safeGetUniform("First").set(0F);
            glowV.setOrthoMatrix(grid);
            nvg = new PostPass(mc.getResourceManager(), "pwpwarfare:nvg", main, swap);
            nvg.addAuxAsset("DepthSampler", depth::getDepthTextureId, width, height);
            nvg.addAuxAsset("SourceSampler", sourceS::getColorTextureId, sw, sh);
            nvg.addAuxAsset("GlowSampler", glowB::getColorTextureId, sw, sh);
            nvg.getEffect().safeGetUniform("SrcSize").set((float) sw, (float) sh);
            // читаем буфер, записанный в этом кадре (writeA переключается после прохода ПНВ)
            nvg.addAuxAsset("ExposureSampler", () -> (writeA ? exposureA : exposureB).getColorTextureId(), 1, 1);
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
        if (exposureToA != null) exposureToA.close();
        if (exposureToB != null) exposureToB.close();
        if (sourcePass != null) sourcePass.close();
        if (poolPass != null) poolPass.close();
        if (glowH != null) glowH.close();
        if (glowV != null) glowV.close();
        if (glowA != null) glowA.destroyBuffers();
        if (glowB != null) glowB.destroyBuffers();
        if (sourceQ != null) sourceQ.destroyBuffers();
        if (sourceS != null) sourceS.destroyBuffers();
        if (swap != null) swap.destroyBuffers();
        if (depth != null) depth.destroyBuffers();
        if (exposureA != null) exposureA.destroyBuffers();
        if (exposureB != null) exposureB.destroyBuffers();
        nvg = blit = exposureToA = exposureToB = sourcePass = poolPass = glowH = glowV = null;
        swap = depth = exposureA = exposureB = sourceQ = sourceS = glowA = glowB = null;
        width = height = -1;
    }
}
