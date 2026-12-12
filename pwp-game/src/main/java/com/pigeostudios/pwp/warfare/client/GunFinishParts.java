package com.pigeostudios.pwp.warfare.client;

import com.pigeostudios.pwp.warfare.finish.FinishBake;
import com.pigeostudios.pwp.warfare.finish.GunParts;
import com.pigeostudios.pwp.warfare.finish.GunParts.Material;
import com.pigeostudios.pwp.warfare.mixin.TaczCubeBoxAccessor;
import com.pigeostudios.pwp.warfare.mixin.TaczCubePerFaceAccessor;
import com.pwp.api.util.LogOnce;
import com.tacz.guns.client.model.BedrockGunModel;
import com.tacz.guns.client.model.bedrock.BedrockCube;
import com.tacz.guns.client.model.bedrock.BedrockCubeBox;
import com.tacz.guns.client.model.bedrock.BedrockCubePerFace;
import com.tacz.guns.client.model.bedrock.BedrockPart;
import com.tacz.guns.client.model.bedrock.BedrockPolygon;
import com.tacz.guns.client.model.bedrock.BedrockVertex;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Разметка модели ствола TaCZ по материалам ({@link GunParts}): обход костей модели, роль по имени кости и предков,
 * цвет родной текстуры под гранями кубика, форма, сглаживание по соседям, ручные правки
 * ({@code assets/pwpwarfare/gun_parts.json}, можно перекрыть ресурспаком). Считается один раз на модель и ствол.
 *
 * <p>Кубики, которых нет в разметке (насадки, гильзы, патроны ленты — их TaCZ рисует внутри рендера ствола), отделка
 * не тонирует вовсе. Для узора у каждого кубика хранится положение кости в системе модели (поза покоя): координаты
 * кубика TaCZ — от точки вращения своей кости, без этого узор рвался бы на каждом стыке костей. Грани кубиков в системе
 * модели ({@link Parts#faces}) — вход запекания узора по текселям ({@link FinishBake}).
 */
@OnlyIn(Dist.CLIENT)
public final class GunFinishParts {
    private static final Logger LOG = LoggerFactory.getLogger(GunFinishParts.class);
    private static final ResourceLocation OVERRIDES = new ResourceLocation("pwpwarfare", "gun_parts.json");

    /**
     * Кубик модели: материал, номер в разметке (для плана запекания {@link FinishBake.Plan#modes}) и положение его
     * кости в системе модели — смещения и повороты позы покоя всех предков (пиксели модели).
     */
    public record Info(Material material, int index, Matrix4f bone) {
        /** Точка кубика (система кости) в системе модели. */
        public Vector3f toModel(float x, float y, float z) {
            return bone.transformPosition(x, y, z, new Vector3f());
        }
    }

    /** Разметка одной модели: кубик → материал; UV-прямоугольники граней — для карты материалов текстуры. */
    public static final class Parts {
        final Object model;
        final IdentityHashMap<Object, Info> cubes = new IdentityHashMap<>();
        final IdentityHashMap<Object, float[]> uv = new IdentityHashMap<>();
        final int[] count = new int[Material.values().length];
        /** Коробки кубиков в системе модели и их материалы — по ним размечается LOD того же ствола. */
        final List<double[]> boxes = new ArrayList<>();

        final List<Material> boxMats = new ArrayList<>();
        /** Грани кубиков в системе модели — для запекания узора по текселям ({@link FinishBake}). */
        final List<FinishBake.Face> faces = new ArrayList<>();

        private final Map<Long, FinishBake.Plan> plans = new HashMap<>();

        /**
         * План запекания под текстуру w×h (считается один раз; можно звать из фонового потока — разметка к этому
         * моменту готова и больше не меняется).
         */
        public synchronized FinishBake.Plan plan(int w, int h) {
            return plans.computeIfAbsent(((long) w << 32) | h, k -> {
                boolean[] skip = new boolean[cubes.size()];
                for (Info i : cubes.values()) skip[i.index()] = i.material() == Material.SKIP;
                return FinishBake.plan(w, h, skip.length, skip, faces);
            });
        }

        Parts(Object model) {
            this.model = model;
        }

        public Info get(Object cube) {
            return cubes.get(cube);
        }

        /**
         * Пиксели текстуры, которые отделка красит ({@code paint}) и которые остаются родными ({@code keep}). Один пиксель
         * у кубиков разных материалов — родной: некрашеный кубик на серой основе вышел бы серым.
         */
        public BitSet[] masks(int w, int h, java.util.function.Predicate<Material> painted) {
            BitSet paint = new BitSet(w * h), keep = new BitSet(w * h);
            for (Map.Entry<Object, Info> e : cubes.entrySet()) {
                float[] r = uv.get(e.getKey());
                if (r == null) continue;
                BitSet into = painted.test(e.getValue().material()) ? paint : keep;
                forEachPixel(r, w, h, k -> into.set(k));
            }
            paint.andNot(keep);
            return new BitSet[] {paint, keep};
        }

        /**
         * Средняя яркость крашеной детали для каждого её пикселя ({@link com.pwp.api.cosmetics.GunFinish#neutralOnPart}):
         * краска кроет деталь одинаково, от текстуры остаются только швы и тени. NaN — пиксель не крашеной детали.
         */
        public float[] partLum(int w, int h, int[] argb, java.util.function.Predicate<Material> painted) {
            float[] out = new float[w * h];
            java.util.Arrays.fill(out, Float.NaN);
            for (Map.Entry<Object, Info> e : cubes.entrySet()) {
                float[] r = uv.get(e.getKey());
                if (r == null || !painted.test(e.getValue().material())) continue;
                double[] sum = new double[2];
                forEachPixel(r, w, h, k -> {
                    if ((argb[k] >>> 24) < 16) return;
                    sum[0] += com.pwp.api.cosmetics.GunFinish.luminance(argb[k]);
                    sum[1]++;
                });
                if (sum[1] == 0) continue;
                float mean = (float) (sum[0] / sum[1]);
                forEachPixel(r, w, h, k -> out[k] = mean);
            }
            return out;
        }

        @Override
        public String toString() {
            StringBuilder sb = new StringBuilder();
            for (Material m : Material.values())
                sb.append(m.name().toLowerCase())
                        .append('=')
                        .append(count[m.ordinal()])
                        .append(' ');
            return sb.toString().trim();
        }
    }

    private static final Map<String, Parts> CACHE = new HashMap<>();
    private static Map<String, Map<String, Material>> overrides;

    private GunFinishParts() {}

    /** Сброс (перезагрузка ресурсов): правки и разметки читаются заново. */
    public static void clear() {
        CACHE.clear();
        overrides = null;
    }

    /**
     * Разметка модели {@code model} ствола {@code gunId} по родной текстуре {@code argb} (w×h). null — модели нет или
     * разметка не удалась (тогда отделка ствол не тонирует).
     */
    public static Parts of(Object model, String gunId, int[] argb, int w, int h) {
        return of(model, gunId, argb, w, h, null);
    }

    /**
     * То же для упрощённой (LOD) модели: кубики (кроме служебных) берут материал у полной модели {@code ref}
     * ({@link GunParts#vote}) — вдали ствол выглядит как вблизи. {@code ref} null — как обычная модель.
     */
    public static Parts of(Object model, String gunId, int[] argb, int w, int h, Parts ref) {
        if (!(model instanceof BedrockGunModel gm)) return null;
        String key = System.identityHashCode(model) + "|" + gunId + (ref != null ? "|lod" : "");
        Parts known = CACHE.get(key);
        if (known != null && known.model == model) return known;
        Parts p = new Parts(model);
        try {
            Map<String, Material> manual =
                    overrides().get(gunId == null ? "" : gunId.toLowerCase(java.util.Locale.ROOT));
            List<String> path = new ArrayList<>();
            for (BedrockPart top : gm.getShouldRender()) walk(top, path, new Matrix4f(), manual, argb, w, h, p, ref);
        } catch (RuntimeException e) {
            LogOnce.warn(LOG, "gunParts." + gunId, "Разметка ствола " + gunId + " не удалась", e);
            return null;
        }
        CACHE.put(key, p);
        if (GunFinishRender.DEBUG_PARTS) LOG.info("Отделка: разметка {} готова — {}", gunId, p);
        return p;
    }

    private static void walk(
            BedrockPart part,
            List<String> path,
            Matrix4f parent,
            Map<String, Material> manual,
            int[] argb,
            int w,
            int h,
            Parts out,
            Parts ref) {
        if (part == null) return;
        // путь — от кости к корню
        path.add(0, part.name == null ? "" : part.name);
        // поза покоя, как TaCZ ставит кость при рисовании (translateAndRotateAndScale), но в пикселях модели и без
        // анимации: узор привязан к детали и не «плывёт», когда затвор или магазин двигаются
        Matrix4f m = new Matrix4f(parent).translate(part.x, part.y, part.z);
        if (part.getInitRotZ() != 0) m.rotateZ(part.getInitRotZ());
        if (part.getInitRotY() != 0) m.rotateY(part.getInitRotY());
        if (part.getInitRotX() != 0) m.rotateX(part.getInitRotX());
        try {
            if (!part.cubes.isEmpty()) classify(part, path, m, manual, argb, w, h, out, ref);
            for (BedrockPart child : part.children) walk(child, path, m, manual, argb, w, h, out, ref);
        } finally {
            path.remove(0);
        }
    }

    private static void classify(
            BedrockPart part,
            List<String> path,
            Matrix4f bone,
            Map<String, Material> manual,
            int[] argb,
            int w,
            int h,
            Parts out,
            Parts ref) {
        GunParts.Role role = GunParts.role(path);
        Material forced = GunParts.override(manual, path);
        List<Object> objs = new ArrayList<>();
        List<GunParts.Cube> cubes = new ArrayList<>();
        for (BedrockCube c : part.cubes) {
            float[] b = bounds(c);
            if (b == null) continue;
            float[] r = uvRects(c);
            int[] wp = woodPixels(r, argb, w, h);
            objs.add(c);
            cubes.add(new GunParts.Cube(b[0], b[1], b[2], b[3], b[4], b[5], wp[0], wp[1]));
            if (r != null) out.uv.put(c, r);
        }
        Material[] mats = new Material[cubes.size()];
        boolean[] amb = new boolean[cubes.size()];
        for (int i = 0; i < cubes.size(); i++) {
            mats[i] = forced != null ? forced : GunParts.decide(role, cubes.get(i));
            amb[i] = forced == null && GunParts.ambiguous(role, cubes.get(i));
            if (ref != null && forced == null && role != GunParts.Role.SKIP) {
                // LOD: имена костей там грубые (у Glock кожух Slide — потомок Barrel), материал — у полной модели в том
                // же месте; имя решает, только если голосовать не по чему
                Material v = GunParts.vote(modelBox(cubes.get(i), bone), ref.boxes, ref.boxMats);
                if (v != null) {
                    mats[i] = v;
                    amb[i] = false;
                }
            }
        }
        GunParts.smooth(cubes, mats, amb);
        int[] here = new int[Material.values().length];
        boolean hidden = GunParts.hiddenVariant(path);
        for (int i = 0; i < objs.size(); i++) {
            Material m = GunParts.finalMaterial(mats[i], forced, role, manual);
            int index = out.cubes.size();
            out.cubes.put(objs.get(i), new Info(m, index, bone));
            addFaces(objs.get(i), index, bone, out.faces);
            out.count[m.ordinal()]++;
            here[m.ordinal()]++;
            if (!hidden) {
                out.boxes.add(modelBox(cubes.get(i), bone));
                out.boxMats.add(m);
            }
        }
        if (GunFinishRender.DEBUG_PARTS) {
            // отладка разметки: имена костей нужны для правок gun_parts.json
            StringBuilder sb = new StringBuilder();
            for (Material m : Material.values())
                if (here[m.ordinal()] > 0)
                    sb.append(m.name().toLowerCase(java.util.Locale.ROOT))
                            .append('=')
                            .append(here[m.ordinal()])
                            .append(' ');
            LOG.info(
                    "Отделка, разметка: {} роль={}{} — {}",
                    String.join("/", path),
                    role,
                    forced != null ? " правка=" + forced : "",
                    sb.toString().trim());
        }
    }

    /** Коробка кубика в системе модели: охват его восьми углов после переноса из системы кости. */
    private static double[] modelBox(GunParts.Cube c, Matrix4f bone) {
        double[] b = {1e9, 1e9, 1e9, -1e9, -1e9, -1e9};
        Vector3f v = new Vector3f();
        for (int i = 0; i < 8; i++) {
            bone.transformPosition(
                    (float) ((i & 1) == 0 ? c.x0() : c.x1()),
                    (float) ((i & 2) == 0 ? c.y0() : c.y1()),
                    (float) ((i & 4) == 0 ? c.z0() : c.z1()),
                    v);
            b[0] = Math.min(b[0], v.x);
            b[1] = Math.min(b[1], v.y);
            b[2] = Math.min(b[2], v.z);
            b[3] = Math.max(b[3], v.x);
            b[4] = Math.max(b[4], v.y);
            b[5] = Math.max(b[5], v.z);
        }
        return b;
    }

    /** Грани кубика (четырёхугольники TaCZ: вершины в системе кости, UV в долях текстуры) → система модели. */
    private static void addFaces(Object cube, int index, Matrix4f bone, List<FinishBake.Face> into) {
        BedrockPolygon[] polys = cube instanceof TaczCubeBoxAccessor a
                ? a.pwp$polygons()
                : cube instanceof TaczCubePerFaceAccessor p ? p.pwp$polygons() : null;
        if (polys == null) return;
        Vector3f v = new Vector3f();
        for (BedrockPolygon poly : polys) {
            if (poly == null || poly.vertices == null || poly.vertices.length != 4) continue;
            float[] pos = new float[12], uv = new float[8];
            for (int i = 0; i < 4; i++) {
                BedrockVertex bv = poly.vertices[i];
                bone.transformPosition(bv.pos.x(), bv.pos.y(), bv.pos.z(), v);
                pos[i * 3] = v.x;
                pos[i * 3 + 1] = v.y;
                pos[i * 3 + 2] = v.z;
                uv[i * 2] = bv.u;
                uv[i * 2 + 1] = bv.v;
            }
            into.add(new FinishBake.Face(index, pos, uv));
        }
    }

    /** Границы кубика (пиксели модели, система кости): x0, y0, z0, x1, y1, z1. */
    static float[] bounds(Object c) {
        if (c instanceof BedrockCubeBox b) return new float[] {b.minX, b.minY, b.minZ, b.maxX, b.maxY, b.maxZ};
        if (c instanceof BedrockCubePerFace b) return new float[] {b.minX, b.minY, b.minZ, b.maxX, b.maxY, b.maxZ};
        return null;
    }

    /** Прямоугольники UV граней кубика (доли текстуры): u0, v0, u1, v1 на грань. */
    static float[] uvRects(Object cube) {
        BedrockPolygon[] polys = cube instanceof TaczCubeBoxAccessor a
                ? a.pwp$polygons()
                : cube instanceof TaczCubePerFaceAccessor p ? p.pwp$polygons() : null;
        if (polys == null) return null;
        float[] out = new float[polys.length * 4];
        int n = 0;
        for (BedrockPolygon poly : polys) {
            if (poly == null || poly.vertices == null || poly.vertices.length == 0) continue;
            float u0 = Float.MAX_VALUE, v0 = Float.MAX_VALUE, u1 = -Float.MAX_VALUE, v1 = -Float.MAX_VALUE;
            for (BedrockVertex v : poly.vertices) {
                u0 = Math.min(u0, v.u);
                v0 = Math.min(v0, v.v);
                u1 = Math.max(u1, v.u);
                v1 = Math.max(v1, v.v);
            }
            out[n++] = u0;
            out[n++] = v0;
            out[n++] = u1;
            out[n++] = v1;
        }
        return java.util.Arrays.copyOf(out, n);
    }

    /** {пикселей дерева, непрозрачных} под гранями кубика. */
    private static int[] woodPixels(float[] r, int[] argb, int w, int h) {
        int[] res = new int[2];
        if (r == null || argb == null) return res;
        forEachPixel(r, w, h, k -> {
            int p = argb[k];
            if ((p >>> 24) < 16) return;
            res[1]++;
            if (GunParts.woodPixel(p)) res[0]++;
        });
        return res;
    }

    private static void forEachPixel(float[] r, int w, int h, java.util.function.IntConsumer f) {
        for (int i = 0; i + 3 < r.length; i += 4) {
            int x0 = (int) Math.floor(Math.min(r[i], r[i + 2]) * w), x1 = (int) Math.ceil(Math.max(r[i], r[i + 2]) * w);
            int y0 = (int) Math.floor(Math.min(r[i + 1], r[i + 3]) * h),
                    y1 = (int) Math.ceil(Math.max(r[i + 1], r[i + 3]) * h);
            for (int y = Math.max(0, y0); y < Math.min(h, y1); y++)
                for (int x = Math.max(0, x0); x < Math.min(w, x1); x++) f.accept(y * w + x);
        }
    }

    private static Map<String, Map<String, Material>> overrides() {
        if (overrides != null) return overrides;
        overrides = new HashMap<>();
        var res = Minecraft.getInstance().getResourceManager().getResource(OVERRIDES);
        if (res.isEmpty()) return overrides;
        try (InputStream in = res.get().open()) {
            overrides = GunParts.parseOverrides(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        } catch (java.io.IOException | RuntimeException e) {
            LOG.warn("Отделка: правки {} не прочитаны", OVERRIDES, e);
        }
        return overrides;
    }
}
