package com.pigeostudios.pwp.warfare.client;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.pigeostudios.pwp.warfare.mixin.LightTextureAccessor;
import com.pwp.api.util.LogOnce;
import java.lang.reflect.Method;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.PostPass;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Тьма ночного слоя — своя, вместо мода True Darkness (тот затемнял карту света, кадр выходил нулевым, и фонарям Open
 * Lights было нечего досвечивать: они восстанавливают цвет поверхности из кадра).
 *
 * <p>Мир рисуется обычной лунной ночью (с потолком «Яркости» {@link ClientLayerSky}), Open Lights досвечивает его
 * фонарями, а затем проход {@code pwpwarfare:night_dark} оставляет каждому пикселю только свет блоков: точка мира по
 * глубине → уровни света блоков и неба из сеток вокруг камеры → доля света блоков в ванильной карте света. Добавку
 * фонарей (кадр после Open Lights − кадр до) проход не трогает, светящееся само (вспышки, трассеры, ники) — тоже.
 * Руки рисуются позже прохода — им на время отрисовки подставляется затемнённая карта света.
 *
 * <p>Порядок в {@code AFTER_LEVEL}: HIGH — копия кадра «до», затем Open Lights (обычный приоритет) досвечивает,
 * LOW — проход, LOWEST — метки мира ({@code WorldMarkersHud}), их тьма не трогает. В трубке ПНВ тьмы нет: прибор
 * усиливает лунный свет, которого глаз не видит.
 */
@OnlyIn(Dist.CLIENT)
@Mod.EventBusSubscriber(modid = "pwpwarfare", value = Dist.CLIENT)
public final class NightDarkness {
    private static final Logger LOG = LoggerFactory.getLogger(NightDarkness.class);

    /** Ближняя сетка: кубик по блоку, сторона (кратна 16 — целые секции). */
    private static final int NEAR = 64;
    /** Дальняя сетка: клетка в блоках и сторона в клетках. */
    private static final int FAR_CELL = 4;

    private static final int FAR = 48;
    /** Срезов сетки в ряд атласа. */
    private static final int TILES = 8;

    private static final long NEAR_REFRESH_MS = 1000L;
    private static final long FAR_REFRESH_MS = 5000L;

    // кадр
    private static boolean active;
    private static boolean darkened;
    private static boolean beforeCopied;
    private static float fogStart, fogEnd, fogShape;
    private static float[] fogColor = {0F, 0F, 0F, 0F};
    private static boolean inHand;
    private static final Matrix4f VIEW = new Matrix4f();

    // GPU
    private static DynamicTexture ratioTex;
    private static DynamicTexture handTex;
    private static DynamicTexture nearTex;
    private static DynamicTexture farTex;
    private static TextureTarget before;
    private static TextureTarget swap;
    private static PostPass pass;
    private static PostPass blit;
    private static int width = -1, height = -1;
    private static boolean failed;

    // сетки
    private static int nearX = Integer.MIN_VALUE, nearY, nearZ;
    private static int farX = Integer.MIN_VALUE, farY, farZ;
    private static long nearBuiltAt, farBuiltAt;

    private static Method shaderPackInUse;
    private static Object irisApi;
    private static boolean irisChecked;

    private NightDarkness() {}

    // ---------- стадии кадра ----------

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onRenderLevel(RenderLevelStageEvent e) {
        RenderLevelStageEvent.Stage stage = e.getStage();
        if (stage == RenderLevelStageEvent.Stage.AFTER_SKY) {
            beginFrame();
        } else if (stage == RenderLevelStageEvent.Stage.AFTER_WEATHER) {
            // туман мира ещё стоит (к AFTER_LEVEL ваниль его уже сбросила)
            fogStart = RenderSystem.getShaderFogStart();
            fogEnd = RenderSystem.getShaderFogEnd();
            fogColor = RenderSystem.getShaderFogColor().clone();
            fogShape = RenderSystem.getShaderFogShape().getIndex();
            // поворот камеры (с креном): в AFTER_LEVEL Forge 47.x отдаёт PoseStack проекции, как у WorldMarkersHud
            VIEW.set(e.getPoseStack().last().pose()).setTranslation(0F, 0F, 0F);
        } else if (stage == RenderLevelStageEvent.Stage.AFTER_LEVEL && active && !darkened) {
            darken(e, beforeCopied);
        }
    }

    /** До Open Lights (он слушает с обычным приоритетом): копия кадра «до фонарей». */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void beforeOpenLights(RenderLevelStageEvent e) {
        if (e.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL || !active || darkened || !ensure()) return;
        RenderTarget main = Minecraft.getInstance().getMainRenderTarget();
        GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, main.frameBufferId);
        GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, before.frameBufferId);
        GlStateManager._glBlitFrameBuffer(
                0, 0, width, height, 0, 0, width, height, GL11.GL_COLOR_BUFFER_BIT, GL11.GL_NEAREST);
        main.bindWrite(false);
        beforeCopied = true;
    }

    /** Тьму ночи делает этот проход (True Darkness выключен {@code TrueDarknessOffMixin}); false — шейдер-пак/ошибка. */
    public static boolean handlesNight() {
        return !failed && !shaderPackInUse();
    }

    /** Руки ({@code GameRendererHandMixin}): с этого момента карта света — затемнённая. */
    public static void handBegin() {
        inHand = true;
    }

    public static void handEnd() {
        inHand = false;
    }

    /** {@code LightTextureHandMixin}: включили карту света, а рисуются руки — подставить затемнённую. */
    public static void onLightLayer() {
        if (inHand && active && handTex != null) RenderSystem.setShaderTexture(2, handTex.getId());
    }

    private static void beginFrame() {
        darkened = false;
        beforeCopied = false;
        active = decide();
        if (!active) return;
        Minecraft mc = Minecraft.getInstance();
        try {
            updateTables(mc, nightFactor(mc.level, mc.getFrameTime()));
            updateGrids(mc.level, mc.gameRenderer.getMainCamera().getPosition());
        } catch (RuntimeException ex) {
            LogOnce.warn(LOG, "night-dark-data", "Night darkness data failed; night stays moonlit", ex);
            active = false;
        }
    }

    /**
     * Темнить кадр: ночь в мире с небом (как темнил True Darkness — любую ночь, не только слоя), ПНВ не перед глазом,
     * не шейдер-пак (у него своя картинка).
     */
    private static boolean decide() {
        if (failed) return false;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || !mc.level.dimensionType().hasSkyLight()) return false;
        if (ClientLayerSky.nvgTubeDown()) return false;
        if (nightFactor(mc.level, mc.getFrameTime()) <= 0.01F) return false;
        return !shaderPackInUse();
    }

    /** 1 — ночь, 0 — день, сумерки — между: по высоте солнца, как небо ванили, без погоды (гроза днём — не ночь). */
    private static float nightFactor(ClientLevel level, float partialTick) {
        float sun = (float) Math.cos(level.getTimeOfDay(partialTick) * Math.PI * 2.0);
        return 1F - Math.max(0F, Math.min(1F, sun * 2F + 0.5F));
    }

    private static boolean shaderPackInUse() {
        if (!irisChecked) {
            irisChecked = true;
            try {
                Class<?> api = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
                irisApi = api.getMethod("getInstance").invoke(null);
                shaderPackInUse = api.getMethod("isShaderPackInUse");
            } catch (ClassNotFoundException ex) {
                irisApi = null;
            } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
                LOG.warn("Iris API unavailable: night darkness ignores shader packs", ex);
                irisApi = null;
            }
        }
        if (irisApi == null) return false;
        try {
            return Boolean.TRUE.equals(shaderPackInUse.invoke(irisApi));
        } catch (ReflectiveOperationException | RuntimeException ex) {
            LogOnce.warn(LOG, "night-dark-iris", "Iris shader pack check failed", ex);
            return false;
        }
    }

    // ---------- карта света ----------

    /**
     * Из ванильной карты света этого кадра: доля, что остаётся ночью (только свет блоков — его яркость сверх «пустой»
     * клетки без света), яркость клетки (для «светится сам») и затемнённая карта для рук.
     */
    private static void updateTables(Minecraft mc, float night) {
        NativeImage lm = ((LightTextureAccessor) mc.gameRenderer.lightTexture()).pwp$lightPixels();
        if (ratioTex == null) {
            ratioTex = new DynamicTexture(16, 16, true);
            handTex = new DynamicTexture(16, 16, true);
        }
        NativeImage ratio = ratioTex.getPixels();
        NativeImage hand = handTex.getPixels();
        if (ratio == null || hand == null) return;
        float empty = lum(lm.getPixelRGBA(0, 0));
        for (int b = 0; b < 16; b++) {
            float blockOnly = Math.max(0F, lum(lm.getPixelRGBA(b, 0)) - empty);
            for (int s = 0; s < 16; s++) {
                int c = lm.getPixelRGBA(b, s);
                float l = lum(c);
                float keep = l > 1e-4F ? Math.min(1F, blockOnly / l) : 0F;
                float r = 1F + (keep - 1F) * night;
                ratio.setPixelRGBA(b, s, 0xFF000000 | (Math.round(l * 255F) << 8) | Math.round(r * 255F));
                int cr = Math.round((c & 0xFF) * r), cg = Math.round(((c >> 8) & 0xFF) * r);
                int cb = Math.round(((c >> 16) & 0xFF) * r);
                hand.setPixelRGBA(b, s, 0xFF000000 | (cb << 16) | (cg << 8) | cr);
            }
        }
        ratioTex.upload();
        ratioTex.setFilter(true, false);
        handTex.upload();
        handTex.setFilter(true, false);
    }

    /** Яркость пикселя NativeImage (ABGR: красный в младшем байте). */
    private static float lum(int abgr) {
        return ((abgr & 0xFF) * 0.2126F + ((abgr >> 8) & 0xFF) * 0.7152F + ((abgr >> 16) & 0xFF) * 0.0722F) / 255F;
    }

    // ---------- сетки уровней света ----------

    private static void updateGrids(ClientLevel level, Vec3 camera) {
        long now = Util.getMillis();
        int cx = SectionPos.blockToSectionCoord((int) Math.floor(camera.x));
        int cy = SectionPos.blockToSectionCoord((int) Math.floor(camera.y));
        int cz = SectionPos.blockToSectionCoord((int) Math.floor(camera.z));
        int half = NEAR / 32;
        int nx = (cx - half) << 4, ny = (cy - half) << 4, nz = (cz - half) << 4;
        if (nearTex == null || nx != nearX || ny != nearY || nz != nearZ || now - nearBuiltAt >= NEAR_REFRESH_MS) {
            nearX = nx;
            nearY = ny;
            nearZ = nz;
            nearBuiltAt = now;
            buildNear(level);
        }
        // дальняя — по зонам в 2 секции: переезжает реже ближней
        int span = FAR * FAR_CELL;
        int fx = ((cx >> 1) << 5) + 16 - span / 2;
        int fy = ((cy >> 1) << 5) + 16 - span / 2;
        int fz = ((cz >> 1) << 5) + 16 - span / 2;
        if (farTex == null || fx != farX || fy != farY || fz != farZ || now - farBuiltAt >= FAR_REFRESH_MS) {
            farX = fx;
            farY = fy;
            farZ = fz;
            farBuiltAt = now;
            buildFar(level);
        }
    }

    private static int texel(int block, int sky) {
        return 0xFF000000 | (sky * 17 << 8) | block * 17;
    }

    private static void buildNear(ClientLevel level) {
        if (nearTex == null) nearTex = new DynamicTexture(TILES * NEAR, (NEAR / TILES) * NEAR, true);
        NativeImage img = nearTex.getPixels();
        if (img == null) return;
        int sections = NEAR / 16;
        for (int sz = 0; sz < sections; sz++) {
            for (int sy = 0; sy < sections; sy++) {
                for (int sx = 0; sx < sections; sx++) {
                    Layers l = layers(
                            level,
                            SectionPos.of(
                                    SectionPos.blockToSectionCoord(nearX) + sx,
                                    SectionPos.blockToSectionCoord(nearY) + sy,
                                    SectionPos.blockToSectionCoord(nearZ) + sz));
                    for (int z = 0; z < 16; z++) {
                        int gz = sz * 16 + z;
                        int ox = (gz % TILES) * NEAR + sx * 16, oy = (gz / TILES) * NEAR + sy * 16;
                        for (int y = 0; y < 16; y++) {
                            for (int x = 0; x < 16; x++) {
                                img.setPixelRGBA(ox + x, oy + y, texel(l.block(x, y, z), l.sky(x, y, z)));
                            }
                        }
                    }
                }
            }
        }
        nearTex.upload();
        nearTex.setFilter(true, false);
    }

    private static void buildFar(ClientLevel level) {
        if (farTex == null) farTex = new DynamicTexture(TILES * FAR, (FAR / TILES) * FAR, true);
        NativeImage img = farTex.getPixels();
        if (img == null) return;
        int per = 16 / FAR_CELL;
        int sections = FAR / per;
        for (int sz = 0; sz < sections; sz++) {
            for (int sy = 0; sy < sections; sy++) {
                for (int sx = 0; sx < sections; sx++) {
                    Layers l = layers(
                            level,
                            SectionPos.of(
                                    SectionPos.blockToSectionCoord(farX) + sx,
                                    SectionPos.blockToSectionCoord(farY) + sy,
                                    SectionPos.blockToSectionCoord(farZ) + sz));
                    for (int cz = 0; cz < per; cz++) {
                        int gz = sz * per + cz;
                        for (int cy = 0; cy < per; cy++) {
                            for (int cx = 0; cx < per; cx++) {
                                // максимум по 8 точкам клетки: центр может прийтись на стену (там свет 0)
                                int block = 0, sky = 0;
                                for (int k = 0; k < 8; k++) {
                                    int x = cx * FAR_CELL + 1 + (k & 1) * 2;
                                    int y = cy * FAR_CELL + 1 + ((k >> 1) & 1) * 2;
                                    int z = cz * FAR_CELL + 1 + ((k >> 2) & 1) * 2;
                                    block = Math.max(block, l.block(x, y, z));
                                    sky = Math.max(sky, l.sky(x, y, z));
                                }
                                int px = (gz % TILES) * FAR + sx * per + cx;
                                int py = (gz / TILES) * FAR + sy * per + cy;
                                img.setPixelRGBA(px, py, texel(block, sky));
                            }
                        }
                    }
                }
            }
        }
        farTex.upload();
        farTex.setFilter(true, false);
    }

    /** Свет секции: слои движка света; слоя нет — ровное значение (неба — по центру секции, блоков — 0). */
    private record Layers(DataLayer blockLayer, DataLayer skyLayer, int skyFlat) {
        int block(int x, int y, int z) {
            return blockLayer == null ? 0 : blockLayer.get(x, y, z);
        }

        int sky(int x, int y, int z) {
            return skyLayer == null ? skyFlat : skyLayer.get(x, y, z);
        }
    }

    private static Layers layers(ClientLevel level, SectionPos sp) {
        if (sp.y() < level.getMinSection()) return new Layers(null, null, 0);
        if (sp.y() >= level.getMaxSection()) return new Layers(null, null, 15);
        var engine = level.getLightEngine();
        DataLayer block = engine.getLayerListener(LightLayer.BLOCK).getDataLayerData(sp);
        DataLayer sky = engine.getLayerListener(LightLayer.SKY).getDataLayerData(sp);
        int skyFlat = sky == null ? level.getBrightness(LightLayer.SKY, sp.center()) : 0;
        return new Layers(block, sky, skyFlat);
    }

    // ---------- проход ----------

    private static void darken(RenderLevelStageEvent e, boolean useBefore) {
        darkened = true;
        if (!ensure() || nearTex == null || farTex == null || ratioTex == null) return;
        Minecraft mc = Minecraft.getInstance();
        RenderTarget main = mc.getMainRenderTarget();
        boolean depthTest = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        boolean blend = GL11.glIsEnabled(GL11.GL_BLEND);
        try {
            Vec3 at = mc.gameRenderer.getMainCamera().getPosition();
            Matrix4f inv = new Matrix4f(e.getProjectionMatrix()).mul(VIEW).invert();
            var fx = pass.getEffect();
            fx.safeGetUniform("InvViewProj").set(inv);
            fx.safeGetUniform("CamNear").set((float) (at.x - nearX), (float) (at.y - nearY), (float) (at.z - nearZ));
            fx.safeGetUniform("CamFar").set((float) (at.x - farX), (float) (at.y - farY), (float) (at.z - farZ));
            fx.safeGetUniform("NearN").set((float) NEAR);
            fx.safeGetUniform("FarN").set((float) FAR);
            fx.safeGetUniform("FarCell").set((float) FAR_CELL);
            fx.safeGetUniform("NearAtlas").set((float) (TILES * NEAR), (float) ((NEAR / TILES) * NEAR));
            fx.safeGetUniform("FarAtlas").set((float) (TILES * FAR), (float) ((FAR / TILES) * FAR));
            fx.safeGetUniform("FogStart").set(fogStart);
            fx.safeGetUniform("FogEnd").set(fogEnd);
            fx.safeGetUniform("FogColor").set(fogColor[0], fogColor[1], fogColor[2], fogColor[3]);
            fx.safeGetUniform("FogShape").set(fogShape);
            fx.safeGetUniform("UseBefore").set(useBefore ? 1F : 0F);
            fx.safeGetUniform("OutSize").set((float) width, (float) height);
            RenderSystem.disableBlend();
            RenderSystem.disableDepthTest();
            RenderSystem.resetTextureMatrix();
            pass.process(0F);
            blit.process(0F);
        } catch (RuntimeException ex) {
            fail(ex);
        } finally {
            main.bindWrite(true);
            if (depthTest) RenderSystem.enableDepthTest();
            if (blend) RenderSystem.enableBlend();
        }
    }

    /** Буферы и проходы под размер кадра; false — шейдер недоступен (ночь остаётся лунной). */
    private static boolean ensure() {
        if (failed) return false;
        Minecraft mc = Minecraft.getInstance();
        RenderTarget main = mc.getMainRenderTarget();
        if (pass != null && main.width == width && main.height == height) return true;
        try {
            close();
            width = main.width;
            height = main.height;
            before = new TextureTarget(width, height, false, Minecraft.ON_OSX);
            swap = new TextureTarget(width, height, false, Minecraft.ON_OSX);
            Matrix4f ortho = new Matrix4f().setOrtho(0F, width, 0F, height, 0.1F, 1000F);
            pass = new PostPass(mc.getResourceManager(), "pwpwarfare:night_dark", main, swap);
            pass.addAuxAsset("BeforeSampler", before::getColorTextureId, width, height);
            pass.addAuxAsset("DepthSampler", main::getDepthTextureId, width, height);
            pass.addAuxAsset("NearSampler", () -> nearTex.getId(), TILES * NEAR, (NEAR / TILES) * NEAR);
            pass.addAuxAsset("FarSampler", () -> farTex.getId(), TILES * FAR, (FAR / TILES) * FAR);
            pass.addAuxAsset("RatioSampler", () -> ratioTex.getId(), 16, 16);
            pass.setOrthoMatrix(ortho);
            blit = new PostPass(mc.getResourceManager(), "blit", swap, main);
            blit.setOrthoMatrix(ortho);
            return true;
        } catch (Exception | LinkageError ex) {
            fail(ex);
            return false;
        }
    }

    private static void fail(Throwable ex) {
        failed = true;
        close();
        LogOnce.warn(LOG, "night-dark-shader", "Night darkness shader unavailable; night stays moonlit", ex);
    }

    private static void close() {
        if (pass != null) pass.close();
        if (blit != null) blit.close();
        if (before != null) before.destroyBuffers();
        if (swap != null) swap.destroyBuffers();
        pass = blit = null;
        before = swap = null;
        width = height = -1;
    }
}
