package com.pigeostudios.pwp.warfare.client;

import com.pigeostudios.pwp.warfare.client.hud.RenderedFov;
import com.pwp.api.util.LogOnce;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.EffectInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.block.TorchBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.fml.ModList;
import org.joml.Vector3f;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Источники света для ореола ПНВ — из мира, а не из картинки: в кадре Minecraft светокамень не ярче освещённого им
 * снега (оба ~0,8), по пикселям источник от стены не отличить. Как в играх (список источников → ореол на экране):
 * светящиеся блоки рядом (скан секций раз в полсекунды) и фонари Open Lights у других игроков (чем точнее луч
 * смотрит в камеру, тем сильнее). Каждый кадр — проекция на экран, {@value #MAX} сильнейших уходят в шейдер
 * ({@code L0..L11}: u, v, дальность вдоль взгляда, сила·99 + полуразмер куба). Шейдер маски ({@code nvg_source})
 * восстанавливает пиксели кадра в точки мира по глубине: внутри куба блока — это сам источник, так ореол повторяет
 * силуэт блока и закрытое стеной не светит. Фонари (полуразмер &lt; 0,1) — точка линзы, их ореол — диск вокруг точки.
 */
@OnlyIn(Dist.CLIENT)
final class NvgLights {
    private static final Logger LOG = LoggerFactory.getLogger(NvgLights.class);
    /** Источников в шейдере (uniform'ы {@code L0..L11}). */
    static final int MAX = 12;
    /** Радиус скана светящихся блоков, блоки. */
    private static final int SCAN_RADIUS = 40;
    /** Свет блока слабее — ореола нет (красный факел 7 даёт слабый). */
    private static final int MIN_EMISSION = 6;
    /** Кандидатов из скана — ближайшие. */
    private static final int MAX_BLOCKS = 256;
    /** Конус фонаря Open Lights: внутренний и внешний полуугол (луч 30°/46°). */
    private static final double BEAM_COS_IN = Math.cos(Math.toRadians(15)), BEAM_COS_OUT = Math.cos(Math.toRadians(26));

    private record Source(double x, double y, double z, float strength, float size) {}

    private static final List<Source> blocks = new ArrayList<>();
    private static final float[] slots = new float[MAX * 4];
    private static int scanTick;
    private static Method activeLights;
    private static boolean openLightsMissing;

    private NvgLights() {}

    /** Клиентский тик при опущенном ПНВ: пересканировать светящиеся блоки раз в 10 тиков. */
    static void tick() {
        if (++scanTick < 10) return;
        scanTick = 0;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;
        BlockPos c = mc.player.blockPosition();
        List<Source> found = new ArrayList<>();
        int minS = SectionPos.blockToSectionCoord(c.getX() - SCAN_RADIUS);
        int maxS = SectionPos.blockToSectionCoord(c.getX() + SCAN_RADIUS);
        int minZ = SectionPos.blockToSectionCoord(c.getZ() - SCAN_RADIUS);
        int maxZ = SectionPos.blockToSectionCoord(c.getZ() + SCAN_RADIUS);
        int minY = Math.max(mc.level.getMinBuildHeight(), c.getY() - SCAN_RADIUS);
        int maxY = Math.min(mc.level.getMaxBuildHeight() - 1, c.getY() + SCAN_RADIUS);
        long r2 = (long) SCAN_RADIUS * SCAN_RADIUS;
        for (int sx = minS; sx <= maxS; sx++) {
            for (int sz = minZ; sz <= maxZ; sz++) {
                LevelChunk chunk = mc.level.getChunkSource().getChunk(sx, sz, false);
                if (chunk == null) continue;
                LevelChunkSection[] sections = chunk.getSections();
                for (int i = 0; i < sections.length; i++) {
                    LevelChunkSection sec = sections[i];
                    if (sec == null || sec.hasOnlyAir()) continue;
                    if (!sec.maybeHas(s -> s.getLightEmission() >= MIN_EMISSION)) continue;
                    int baseY = SectionPos.sectionToBlockCoord(chunk.getMinSection() + i);
                    if (baseY + 15 < minY || baseY > maxY) continue;
                    for (int y = 0; y < 16; y++) {
                        for (int z = 0; z < 16; z++) {
                            for (int x = 0; x < 16; x++) {
                                BlockState st = sec.getBlockState(x, y, z);
                                int e = st.getLightEmission();
                                if (e < MIN_EMISSION) continue;
                                int wx = (sx << 4) + x, wy = baseY + y, wz = (sz << 4) + z;
                                long dx = wx - c.getX(), dy = wy - c.getY(), dz = wz - c.getZ();
                                if (dx * dx + dy * dy + dz * dz > r2) continue;
                                found.add(source(mc, st, new BlockPos(wx, wy, wz), e));
                            }
                        }
                    }
                }
            }
        }
        found.sort((a, b) -> Double.compare(dist2(a, c), dist2(b, c)));
        blocks.clear();
        blocks.addAll(found.subList(0, Math.min(found.size(), MAX_BLOCKS)));
    }

    /**
     * Куб источника (шейдер ищет пиксели кадра внутри него): полный блок (светокамень, фонарь моря) светит целиком; у
     * факела — только пламя на верхушке (палка не светит); у фонаря, свечи и прочих — по форме блока.
     */
    private static Source source(Minecraft mc, BlockState st, BlockPos pos, int emission) {
        float strength = emission / 15F;
        if (st.isCollisionShapeFullBlock(mc.level, pos)) {
            return new Source(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, strength, 0.5F);
        }
        VoxelShape shape = st.getShape(mc.level, pos);
        AABB b = shape.isEmpty() ? new AABB(0.3, 0.3, 0.3, 0.7, 0.7, 0.7) : shape.bounds();
        if (st.getBlock() instanceof TorchBlock) {
            Vec3 c = b.getCenter();
            return new Source(pos.getX() + c.x, pos.getY() + b.maxY - 0.04, pos.getZ() + c.z, strength, 0.13F);
        }
        Vec3 c = b.getCenter();
        float half =
                (float) Math.max(0.12, Math.min(0.5, Math.max(b.getXsize(), Math.max(b.getYsize(), b.getZsize())) / 2));
        return new Source(pos.getX() + c.x, pos.getY() + c.y, pos.getZ() + c.z, strength, half);
    }

    private static double dist2(Source s, BlockPos c) {
        double dx = s.x - c.getX(), dy = s.y - c.getY(), dz = s.z - c.getZ();
        return dx * dx + dy * dy + dz * dz;
    }

    /** Собрать источники кадра (раз за кадр, до {@link #apply}). */
    static void prepare() {
        fill(tanHalfFov());
    }

    /** Источники кадра → uniform'ы {@code L0..L11} прохода (сила 0 — слот пуст). */
    static void apply(EffectInstance fx) {
        for (int i = 0; i < MAX; i++) {
            fx.safeGetUniform("L" + i).set(slots[i * 4], slots[i * 4 + 1], slots[i * 4 + 2], slots[i * 4 + 3]);
        }
    }

    private static void fill(float tanHalfFov) {
        Arrays.fill(slots, 0F);
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        Camera cam = mc.gameRenderer.getMainCamera();
        Vec3 eye = cam.getPosition();
        Vector3f look = cam.getLookVector();
        Vector3f up = cam.getUpVector();
        Vector3f right = new Vector3f(look).cross(up);
        float aspect =
                (float) mc.getWindow().getWidth() / Math.max(1, mc.getWindow().getHeight());
        float[] score = new float[MAX];
        for (Source s : blocks) offer(s, eye, look, up, right, tanHalfFov, aspect, score);
        for (Source s : flashlights(eye, mc)) offer(s, eye, look, up, right, tanHalfFov, aspect, score);
    }

    private static void offer(
            Source s, Vec3 eye, Vector3f look, Vector3f up, Vector3f right, float tan, float aspect, float[] score) {
        double rx = s.x - eye.x, ry = s.y - eye.y, rz = s.z - eye.z;
        double fwd = rx * look.x() + ry * look.y() + rz * look.z();
        if (fwd < 0.3) return;
        double nx = (rx * right.x() + ry * right.y() + rz * right.z()) / fwd / tan / aspect;
        double ny = (rx * up.x() + ry * up.y() + rz * up.z()) / fwd / tan;
        if (Math.abs(nx) > 1.15 || Math.abs(ny) > 1.15) return;
        float sc = s.strength / (1F + (float) fwd * 0.04F);
        int worst = 0;
        for (int i = 1; i < MAX; i++) if (score[i] < score[worst]) worst = i;
        if (sc <= score[worst]) return;
        score[worst] = sc;
        int o = worst * 4;
        slots[o] = (float) (nx * 0.5 + 0.5);
        slots[o + 1] = (float) (ny * 0.5 + 0.5);
        slots[o + 2] = (float) fwd;
        slots[o + 3] = Math.round(Math.min(1F, s.strength) * 99F) + Math.min(0.99F, s.size);
    }

    /** Фонари Open Lights (TACZ Open Lights) у других: сила — насколько луч смотрит в камеру. */
    private static List<Source> flashlights(Vec3 eye, Minecraft mc) {
        if (openLightsMissing) return List.of();
        List<Source> out = new ArrayList<>();
        try {
            if (activeLights == null) {
                if (!ModList.get().isLoaded("taczopenlights")) {
                    openLightsMissing = true;
                    return List.of();
                }
                activeLights = Class.forName("com.cappleapple.taczflashierflashlights.client.WeaponLightManager")
                        .getMethod("activeLights");
            }
            UUID me = mc.player == null ? null : mc.player.getUUID();
            for (Object beam : (Collection<?>) activeLights.invoke(null)) {
                Class<?> bc = beam.getClass();
                UUID id = (UUID) bc.getMethod("id").invoke(beam);
                if (id != null && id.equals(me)) continue;
                Vec3 at = (Vec3) bc.getMethod("worldOrigin").invoke(beam);
                Vec3 dir = (Vec3) bc.getMethod("worldDirection").invoke(beam);
                Vec3 toEye = eye.subtract(at);
                double d = toEye.length();
                if (d < 0.5) continue;
                double cos = dir.normalize().dot(toEye.scale(1.0 / d));
                // в луче — слепит; сбоку — видна лишь линза
                double t = Math.max(0.0, Math.min(1.0, (cos - BEAM_COS_OUT) / (BEAM_COS_IN - BEAM_COS_OUT)));
                float strength = (float) (0.2 + 0.8 * t * t * (3 - 2 * t));
                out.add(new Source(at.x, at.y, at.z, strength, 0.06F));
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            openLightsMissing = true;
            LogOnce.warn(LOG, "nvg-openlights", "Open Lights flashlights unavailable for NVG halo", e);
        }
        return out;
    }

    private static float tanHalfFov() {
        return (float) Math.tan(Math.toRadians(RenderedFov.get() / 2.0));
    }
}
