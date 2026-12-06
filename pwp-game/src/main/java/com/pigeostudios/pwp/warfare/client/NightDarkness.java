package com.pigeostudios.pwp.warfare.client;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.pigeostudios.pwp.warfare.mixin.LightTextureAccessor;
import com.pwp.api.util.LogOnce;
import java.lang.reflect.Method;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.PostPass;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.state.BlockState;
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

    /**
     * Доля лунного света, что остаётся на открытом месте: силуэты и рельеф видны, цвета и детали — нет (как ночь Squad
     * без ПНВ); в помещении луны нет — там темно. В технике больше: приборы и ночные прицелы экипажа.
     */
    private static final float MOON = 0.4F;

    private static final float MOON_VEHICLE = 0.7F;
    /** Сила тьмы у камеры (руки; мир — в night_dark.fsh: вдвое слабее рядом, к 48 блокам полная). */
    private static final float DARK_NEAR = 0.5F;
    /** Усиление фонаря сверх возврата вычтенной лунной сцены. */
    private static final float FLASH_BOOST = 1.6F;
    /** Множитель добавки фонарей этого кадра (по свету у камеры). */
    private static float flashGain = 1F;

    /** Отладка ({@code -Dpwp.night.debug=true}): левая половина кадра — уровни света и туман цветом. */
    private static final boolean DEBUG = Boolean.getBoolean("pwp.night.debug");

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
    private static TextureTarget before;
    private static TextureTarget swap;
    private static PostPass pass;
    private static PostPass blit;
    private static int width = -1, height = -1;
    private static boolean failed;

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
        return !failed && !com.pwp.api.match.layer.NightShelf.SHELVED && !shaderPackInUse();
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

    /** Строка для самопроверки: включён ли проход, туман кадра, начало ближней сетки. */
    static String debugLine() {
        return String.format(
                java.util.Locale.ROOT,
                "тьма %s/%s, туман %.1f..%.1f форма %.0f цвет %.3f %.3f %.3f %.3f, сетка %d %d %d, у глаз в сетке %s, ошибка %s",
                active,
                darkened,
                fogStart,
                fogEnd,
                fogShape,
                fogColor[0],
                fogColor[1],
                fogColor[2],
                fogColor[3],
                NEAR_GRID.x,
                NEAR_GRID.y,
                NEAR_GRID.z,
                eyeLevels(),
                failed);
    }

    private static String eyeLevels() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return "-";
        Vec3 e = mc.player.getEyePosition();
        int[] l = NEAR_GRID.levelsAt(e.x, e.y, e.z);
        return l == null ? "нет" : "блоки " + l[0] + ", небо " + l[1];
    }

    private static void beginFrame() {
        darkened = false;
        beforeCopied = false;
        active = decide();
        if (!active) return;
        Minecraft mc = Minecraft.getInstance();
        try {
            Vec3 cam = mc.gameRenderer.getMainCamera().getPosition();
            float moon = mc.player.isPassenger() ? MOON_VEHICLE : MOON;
            NativeImage lm = updateTables(mc, nightFactor(mc.level, mc.getFrameTime()), moon);
            updateGrids(mc.level, cam);
            // Open Lights добавляет (отражение − сцена)·свет, где сцена ≈ отражение·свет карты у камеры: в темноте
            // сцену мы гасим — возвращаем вычтенное, ÷(1 − свет у камеры), и чуть усиливаем
            int[] at = NEAR_GRID.levelsAt(cam.x, cam.y, cam.z);
            float ambient = at == null || lm == null ? 0F : Math.min(0.75F, lum(lm.getPixelRGBA(at[0], at[1])));
            flashGain = Math.min(4F, FLASH_BOOST / (1F - ambient));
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
        // ночной режим отложен (NightShelf): своей тьмы нет, ночь — ванильная лунная
        if (failed || com.pwp.api.match.layer.NightShelf.SHELVED) return false;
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
    private static NativeImage updateTables(Minecraft mc, float night, float moon) {
        NativeImage lm = ((LightTextureAccessor) mc.gameRenderer.lightTexture()).pwp$lightPixels();
        if (ratioTex == null) {
            ratioTex = new DynamicTexture(16, 16, true);
            handTex = new DynamicTexture(16, 16, true);
        }
        NativeImage ratio = ratioTex.getPixels();
        NativeImage hand = handTex.getPixels();
        if (ratio == null || hand == null) return lm;
        float empty = lum(lm.getPixelRGBA(0, 0));
        for (int b = 0; b < 16; b++) {
            float blockLum = lum(lm.getPixelRGBA(b, 0));
            float blockOnly = Math.max(0F, blockLum - empty);
            for (int s = 0; s < 16; s++) {
                int c = lm.getPixelRGBA(b, s);
                float l = lum(c);
                // остаётся свет блоков и доля луны (вклад неба сверх «блоки без неба»)
                float skyPart = Math.max(0F, l - blockLum);
                float keep = l > 1e-4F ? Math.min(1F, (blockOnly + moon * skyPart) / l) : 0F;
                float r = 1F + (keep - 1F) * night;
                ratio.setPixelRGBA(b, s, 0xFF000000 | (Math.round(l * 255F) << 8) | Math.round(r * 255F));
                // руки у камеры: тьма вблизи слабее (как в night_dark.fsh)
                float rh = 1F + (r - 1F) * DARK_NEAR;
                int cr = Math.round((c & 0xFF) * rh), cg = Math.round(((c >> 8) & 0xFF) * rh);
                int cb = Math.round(((c >> 16) & 0xFF) * rh);
                hand.setPixelRGBA(b, s, 0xFF000000 | (cb << 16) | (cg << 8) | cr);
            }
        }
        ratioTex.upload();
        ratioTex.setFilter(true, false);
        handTex.upload();
        handTex.setFilter(true, false);
        return lm;
    }

    /** Яркость пикселя NativeImage (ABGR: красный в младшем байте). */
    private static float lum(int abgr) {
        return ((abgr & 0xFF) * 0.2126F + ((abgr >> 8) & 0xFF) * 0.7152F + ((abgr >> 16) & 0xFF) * 0.0722F) / 255F;
    }

    // ---------- сетки уровней света ----------

    /**
     * Сетка уровней света вокруг камеры: срезы по z в атласе {@link #TILES} в ряд, r — свет блоков, g — неба (×17).
     * Уровни — только через {@code getBrightness}: Starlight подменяет движок света, и его «сырые» слои
     * ({@code getDataLayerData}) расходятся с настоящим светом (свет факела не попадал в сетку). Строится по нескольку
     * срезов за кадр в запасной картинке и показывается целиком, когда готова; далеко переехала — сразу вся.
     */
    private static final class Grid {
        final int n, cell, perFrame;
        final int[][] points;
        DynamicTexture tex;
        NativeImage work;
        /** Показанное начало сетки (блоки) и начало строящейся. */
        int x = Integer.MIN_VALUE, y, z, wx, wy, wz;

        int slice = -1;

        Grid(int n, int cell, int perFrame, int[][] points) {
            this.n = n;
            this.cell = cell;
            this.perFrame = perFrame;
            this.points = points;
        }

        int w() {
            return TILES * n;
        }

        int h() {
            return (n / TILES) * n;
        }

        void update(ClientLevel level, int dx, int dy, int dz) {
            if (tex == null) {
                tex = new DynamicTexture(w(), h(), true);
                work = new NativeImage(w(), h(), true);
            }
            int span = n * cell / 2;
            boolean far = x == Integer.MIN_VALUE
                    || Math.abs(dx - x) > span
                    || Math.abs(dy - y) > span
                    || Math.abs(dz - z) > span;
            if (far || slice < 0) {
                wx = dx;
                wy = dy;
                wz = dz;
                slice = 0;
            }
            int until = far ? n : Math.min(n, slice + perFrame);
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
            for (; slice < until; slice++) fillSlice(level, slice, pos);
            if (slice >= n) {
                NativeImage shown = tex.getPixels();
                if (shown != null) {
                    shown.copyFrom(work);
                    tex.upload();
                    tex.setFilter(true, false);
                    x = wx;
                    y = wy;
                    z = wz;
                }
                slice = -1;
            }
        }

        private void fillSlice(ClientLevel level, int gz, BlockPos.MutableBlockPos pos) {
            int min = level.getMinBuildHeight(), max = level.getMaxBuildHeight();
            int tx = (gz % TILES) * n, ty = (gz / TILES) * n;
            for (int gy = 0; gy < n; gy++) {
                for (int gx = 0; gx < n; gx++) {
                    // максимум по точкам клетки: одна может прийтись на стену (там свет 0)
                    int block = 0, sky = 0;
                    for (int[] o : points) {
                        int by = wy + gy * cell + o[1];
                        if (by >= max) {
                            sky = 15;
                            continue;
                        }
                        if (by < min) continue;
                        pos.set(wx + gx * cell + o[0], by, wz + gz * cell + o[2]);
                        int b = level.getBrightness(LightLayer.BLOCK, pos);
                        int s = level.getBrightness(LightLayer.SKY, pos);
                        if (b < 15 || s < 15) {
                            // куст, листва, забор: блок держит свет, но не целый куб — игра рисует его и землю под ним
                            // светом соседей; у нас клетка была бы тёмной («чёрный хитбокс» вокруг куста)
                            BlockState st = level.getBlockState(pos);
                            if (!st.isAir() && st.getLightBlock(level, pos) > 0 && !st.isSolidRender(level, pos)) {
                                int ox = pos.getX(), oy = pos.getY(), oz = pos.getZ();
                                for (Direction d : Direction.values()) {
                                    pos.set(ox + d.getStepX(), oy + d.getStepY(), oz + d.getStepZ());
                                    b = Math.max(b, level.getBrightness(LightLayer.BLOCK, pos) - 1);
                                    s = Math.max(s, level.getBrightness(LightLayer.SKY, pos) - 1);
                                }
                            }
                        }
                        block = Math.max(block, b);
                        sky = Math.max(sky, s);
                    }
                    work.setPixelRGBA(tx + gx, ty + gy, 0xFF000000 | (sky * 17 << 8) | block * 17);
                }
            }
        }

        /** Уровни (блок, небо) в клетке, где точка мира, или null — вне сетки/ещё не построена. */
        int[] levelsAt(double px, double py, double pz) {
            NativeImage img = tex == null ? null : tex.getPixels();
            if (img == null || x == Integer.MIN_VALUE) return null;
            int gx = (int) Math.floor((px - x) / cell), gy = (int) Math.floor((py - y) / cell);
            int gz = (int) Math.floor((pz - z) / cell);
            if (gx < 0 || gy < 0 || gz < 0 || gx >= n || gy >= n || gz >= n) return null;
            int c = img.getPixelRGBA((gz % TILES) * n + gx, (gz / TILES) * n + gy);
            return new int[] {(c & 0xFF) / 17, ((c >> 8) & 0xFF) / 17};
        }

        void close() {
            if (tex != null) tex.close();
            if (work != null) work.close();
            tex = null;
            work = null;
            x = Integer.MIN_VALUE;
            slice = -1;
        }
    }

    /** Ближняя: по блоку, целыми секциями вокруг камеры; 4 среза за кадр — обновление ~16 кадров. */
    private static final Grid NEAR_GRID = new Grid(NEAR, 1, 4, new int[][] {{0, 0, 0}});
    /** Дальняя: клетки по {@link #FAR_CELL} блока, 4 точки на клетку; срез за кадр — ~48 кадров. */
    private static final Grid FAR_GRID =
            new Grid(FAR, FAR_CELL, 1, new int[][] {{1, 1, 1}, {3, 1, 3}, {1, 3, 3}, {3, 3, 1}});

    private static void updateGrids(ClientLevel level, Vec3 camera) {
        int cx = SectionPos.blockToSectionCoord((int) Math.floor(camera.x));
        int cy = SectionPos.blockToSectionCoord((int) Math.floor(camera.y));
        int cz = SectionPos.blockToSectionCoord((int) Math.floor(camera.z));
        int half = NEAR / 32;
        NEAR_GRID.update(level, (cx - half) << 4, (cy - half) << 4, (cz - half) << 4);
        // дальняя — по зонам в 2 секции: переезжает реже ближней
        int span = FAR * FAR_CELL;
        FAR_GRID.update(
                level,
                ((cx >> 1) << 5) + 16 - span / 2,
                ((cy >> 1) << 5) + 16 - span / 2,
                ((cz >> 1) << 5) + 16 - span / 2);
    }

    // ---------- проход ----------

    private static void darken(RenderLevelStageEvent e, boolean useBefore) {
        darkened = true;
        if (!ensure() || NEAR_GRID.x == Integer.MIN_VALUE || FAR_GRID.x == Integer.MIN_VALUE || ratioTex == null)
            return;
        Minecraft mc = Minecraft.getInstance();
        RenderTarget main = mc.getMainRenderTarget();
        boolean depthTest = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        boolean blend = GL11.glIsEnabled(GL11.GL_BLEND);
        try {
            Vec3 at = mc.gameRenderer.getMainCamera().getPosition();
            Matrix4f inv = new Matrix4f(e.getProjectionMatrix()).mul(VIEW).invert();
            var fx = pass.getEffect();
            fx.safeGetUniform("InvViewProj").set(inv);
            fx.safeGetUniform("CamNear")
                    .set((float) (at.x - NEAR_GRID.x), (float) (at.y - NEAR_GRID.y), (float) (at.z - NEAR_GRID.z));
            fx.safeGetUniform("CamFar")
                    .set((float) (at.x - FAR_GRID.x), (float) (at.y - FAR_GRID.y), (float) (at.z - FAR_GRID.z));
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
            fx.safeGetUniform("FlashGain").set(flashGain);
            fx.safeGetUniform("Debug").set(DEBUG ? 1F : 0F);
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
            pass.addAuxAsset("NearSampler", () -> NEAR_GRID.tex.getId(), TILES * NEAR, (NEAR / TILES) * NEAR);
            pass.addAuxAsset("FarSampler", () -> FAR_GRID.tex.getId(), TILES * FAR, (FAR / TILES) * FAR);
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
