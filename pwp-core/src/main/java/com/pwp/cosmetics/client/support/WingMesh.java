package com.pwp.cosmetics.client.support;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Крыло из картинки: непрозрачные пиксели выдавливаются в объём толщиной в пиксель — как предмет в руке (лицо и
 * изнанка целиком картинкой, вырез — альфой; боковые грани только по краю силуэта, поэтому граней ~периметр, а не
 * пиксели×6). Картинку рисует владелец генерацией ({@code docs/SUPPORT.md}), код ничего не рисует: нет картинки — нет
 * крыльев. Соглашение картинки: правое крыло со спины, левый край — сустав у позвоночника, верх — передняя кромка.
 */
@OnlyIn(Dist.CLIENT)
final class WingMesh {
    private static final Logger LOG = LoggerFactory.getLogger(WingMesh.class);

    /** Длина крыла от сустава до кончика (блоки). */
    static final float LENGTH = 1.15F;
    /** Строка сустава (доля высоты картинки сверху). */
    static final float HINGE = 0.3F;

    private static final Map<ResourceLocation, Optional<WingMesh>> CACHE = new ConcurrentHashMap<>();

    /** Четыре вершины (x, y, z) и uv, нормаль. */
    private record Quad(float[] p, float[] uv, float nx, float ny, float nz) {}

    private final List<Quad> quads;

    private WingMesh(List<Quad> quads) {
        this.quads = quads;
    }

    /** Сетка по картинке (один раз на картинку); нет картинки или битая — null. */
    static WingMesh get(ResourceLocation tex) {
        return CACHE.computeIfAbsent(tex, WingMesh::load).orElse(null);
    }

    private static Optional<WingMesh> load(ResourceLocation tex) {
        Optional<Resource> res = Minecraft.getInstance().getResourceManager().getResource(tex);
        if (res.isEmpty()) {
            LOG.info("Крылья поддержки: нет картинки {} — крылья не рисуются, пока её не положат", tex);
            return Optional.empty();
        }
        try (InputStream in = res.get().open();
                NativeImage img = NativeImage.read(in)) {
            return Optional.of(build(img));
        } catch (Exception e) {
            LOG.warn("Крылья поддержки: картинка {} не прочитана", tex, e);
            return Optional.empty();
        }
    }

    private static boolean solid(NativeImage img, int x, int y) {
        if (x < 0 || y < 0 || x >= img.getWidth() || y >= img.getHeight()) return false;
        return ((img.getPixelRGBA(x, y) >>> 24) & 0xFF) > 24;
    }

    static WingMesh build(NativeImage img) {
        int w = img.getWidth(), h = img.getHeight();
        float px = LENGTH / w;
        float half = px * 0.5F;
        float hy = h * HINGE;
        List<Quad> out = new ArrayList<>();
        float x1 = w * px, y0 = -hy * px, y1 = (h - hy) * px;
        // лицо (к зрителю со спины, +z) и изнанка: вся картинка, прозрачное отсекает альфа
        out.add(new Quad(
                new float[] {0, y0, half, 0, y1, half, x1, y1, half, x1, y0, half},
                new float[] {0, 0, 0, 1, 1, 1, 1, 0},
                0,
                0,
                1));
        out.add(new Quad(
                new float[] {x1, y0, -half, x1, y1, -half, 0, y1, -half, 0, y0, -half},
                new float[] {1, 0, 1, 1, 0, 1, 0, 0},
                0,
                0,
                -1));
        // боковые грани по краю силуэта: цвет — середина своего пикселя
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                if (!solid(img, x, y)) continue;
                float u = (x + 0.5F) / w, v = (y + 0.5F) / h;
                float[] uv = {u, v, u, v, u, v, u, v};
                float ax = x * px, bx = (x + 1) * px, ay = (y - hy) * px, by = (y + 1 - hy) * px;
                if (!solid(img, x - 1, y))
                    out.add(new Quad(
                            new float[] {ax, ay, -half, ax, by, -half, ax, by, half, ax, ay, half}, uv, -1, 0, 0));
                if (!solid(img, x + 1, y))
                    out.add(new Quad(
                            new float[] {bx, ay, half, bx, by, half, bx, by, -half, bx, ay, -half}, uv, 1, 0, 0));
                if (!solid(img, x, y - 1))
                    out.add(new Quad(
                            new float[] {ax, ay, half, bx, ay, half, bx, ay, -half, ax, ay, -half}, uv, 0, -1, 0));
                if (!solid(img, x, y + 1))
                    out.add(new Quad(
                            new float[] {ax, by, -half, bx, by, -half, bx, by, half, ax, by, half}, uv, 0, 1, 0));
            }
        }
        return new WingMesh(out);
    }

    /** Нарисовать в текущей системе позы (сустав — в начале координат, крыло — вдоль +X, вниз — +Y). */
    void render(PoseStack pose, VertexConsumer vc, int light) {
        Matrix4f m = pose.last().pose();
        Matrix3f n = pose.last().normal();
        for (Quad q : quads) {
            for (int i = 0; i < 4; i++) {
                vc.vertex(m, q.p[i * 3], q.p[i * 3 + 1], q.p[i * 3 + 2])
                        .color(255, 255, 255, 255)
                        .uv(q.uv[i * 2], q.uv[i * 2 + 1])
                        .overlayCoords(OverlayTexture.NO_OVERLAY)
                        .uv2(light)
                        .normal(n, q.nx, q.ny, q.nz)
                        .endVertex();
            }
        }
    }

    /** Сбросить кэш (картинку заменили — перезагрузка ресурсов). */
    static void clear() {
        CACHE.clear();
    }
}
