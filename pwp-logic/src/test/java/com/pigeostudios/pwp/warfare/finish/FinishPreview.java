package com.pigeostudios.pwp.warfare.finish;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.pigeostudios.pwp.warfare.finish.GunParts.Material;
import com.pwp.api.cosmetics.GunFinish;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import javax.imageio.ImageIO;

/**
 * Превью отделок без игры (docs/WEAPON_SKINS.md): читает geo-модель ствола из ганпака (Bedrock geometry) и его
 * текстуру, размечает материалы теми же правилами ({@link GunParts}), запекает отделку ({@link FinishBake}) и рисует
 * ствол сбоку и в три четверти программным растеризатором. Не тест — инструмент:
 *
 * <pre>java -cp &lt;классы pwp-logic + тестов + gson&gt; com.pigeostudios.pwp.warfare.finish.FinishPreview
 *     &lt;geo.json&gt; &lt;texture.png&gt; &lt;gunId&gt; &lt;отделки через запятую&gt; &lt;out.png&gt; [gun_parts.json]</pre>
 *
 * Лист: строка на отделку; столбцы — прежний путь (кубик — один цвет), запечённая новая, износ 450, износ 900 с другим
 * узором экземпляра. Кости и повороты читаются упрощённо (без анимаций и скрытых вариантов) — вид в игре проверяется
 * в игре, здесь подбирают узор и износ.
 */
public final class FinishPreview {
    private FinishPreview() {}

    private record Quad(int cube, float[] pos, float[] uv) {}

    private static final class Model {
        int texW, texH;
        final List<Quad> quads = new ArrayList<>();
        final List<Material> mats = new ArrayList<>();
        final List<double[]> boxes = new ArrayList<>();
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 5) {
            System.err.println("FinishPreview <geo.json> <texture.png> <gunId> <finishes> <out.png> [gun_parts.json]");
            return;
        }
        BufferedImage tex = ImageIO.read(new File(args[1]));
        int w = tex.getWidth(), h = tex.getHeight();
        int[] src = tex.getRGB(0, 0, w, h, null, 0, w);
        Map<String, Material> manual = null;
        if (args.length > 5)
            manual = GunParts.parseOverrides(Files.readString(Path.of(args[5]), StandardCharsets.UTF_8))
                    .get(args[2].toLowerCase(Locale.ROOT));
        Model m = load(Path.of(args[0]), src, w, h, manual);
        int cubes = m.mats.size();
        boolean[] skip = new boolean[cubes];
        for (int c = 0; c < cubes; c++) skip[c] = m.mats.get(c) == Material.SKIP;
        List<FinishBake.Face> faces = new ArrayList<>();
        for (Quad q : m.quads) faces.add(new FinishBake.Face(q.cube, q.pos, q.uv));
        long t0 = System.nanoTime();
        FinishBake.Plan plan = FinishBake.plan(w, h, cubes, skip, faces);
        System.out.printf(
                Locale.ROOT,
                "%s: кубиков %d, текстура %dx%d, запечено %d, цветом кубика %d, по соседям %d; план %.0f мс%n",
                args[2],
                cubes,
                w,
                h,
                plan.count(FinishBake.Mode.BAKED),
                plan.count(FinishBake.Mode.TINT),
                plan.count(FinishBake.Mode.FOLLOW),
                (System.nanoTime() - t0) / 1e6);

        String[] ids = args[3].split(",");
        int cellW = 640, cellH = 420, cols = 4;
        BufferedImage sheet = new BufferedImage(cellW * cols, cellH * (ids.length + 1), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = sheet.createGraphics();
        g.setColor(new Color(0x2A2D33));
        g.fillRect(0, 0, sheet.getWidth(), sheet.getHeight());
        g.setColor(Color.WHITE);
        // родной ствол и разметка
        draw(sheet, 0, 0, cellW, cellH, m, src, w, h, null);
        g.drawString(args[2] + " — родной", 6, 14);
        float[][] dbg = new float[cubes][];
        for (int c = 0; c < cubes; c++) {
            int rgb = m.mats.get(c).debugRgb;
            dbg[c] = new float[] {((rgb >> 16) & 0xFF) / 255F, ((rgb >> 8) & 0xFF) / 255F, (rgb & 0xFF) / 255F};
        }
        int[] grey = new int[src.length];
        for (int k = 0; k < src.length; k++) grey[k] = (src[k] & 0xFF000000) | 0xC0C0C0;
        draw(sheet, cellW, 0, cellW, cellH, m, grey, w, h, dbg);
        g.drawString("материалы: корпус синий, дерево зелёное, металл красный, магазин жёлтый", cellW + 6, 14);
        float[][] modes = new float[cubes][];
        for (int c = 0; c < cubes; c++)
            modes[c] = switch (plan.modes[c]) {
                case BAKED -> new float[] {0.3F, 0.9F, 0.4F};
                case FOLLOW -> new float[] {0.95F, 0.85F, 0.2F};
                case TINT -> new float[] {0.9F, 0.3F, 0.3F};
            };
        draw(sheet, cellW * 2, 0, cellW, cellH, m, grey, w, h, modes);
        g.drawString("режим: зелёный — запечён, жёлтый — по соседям, красный — цветом кубика", cellW * 2 + 6, 14);

        for (int i = 0; i < ids.length; i++) {
            GunFinish f = GunFinish.of(ids[i].trim());
            if (f == null) continue;
            int y = cellH * (i + 1);
            BitSet paint = new BitSet(w * h), keep = new BitSet(w * h);
            float[] partLum = new float[w * h];
            java.util.Arrays.fill(partLum, Float.NaN);
            masks(m, f, w, h, src, paint, keep, partLum);
            double[] range = GunFinish.lumRange(src);
            // прежний путь: серая основа + цвет кубика
            int[] neutral = new int[src.length];
            for (int k = 0; k < src.length; k++)
                neutral[k] = !paint.get(k)
                        ? src[k]
                        : !Float.isNaN(partLum[k])
                                ? GunFinish.neutralOnPart(src[k], partLum[k], k % w, k / w, w, h, 0)
                                : GunFinish.neutral(src[k], range[0], range[1], k % w, k / w, w, h, 0);
            draw(sheet, 0, y, cellW, cellH, m, neutral, w, h, tints(m, f, plan, true, 0, 0));
            g.drawString(f.id() + " — было (кубик = цвет)", 6, y + 14);
            int[][] variants = {{0, 0}, {450, 0}, {900, 517}};
            for (int v = 0; v < variants.length; v++) {
                long t1 = System.nanoTime();
                int[] baked = FinishBake.bake(plan, src, paint, partLum, range, f, variants[v][0], variants[v][1]);
                double ms = (System.nanoTime() - t1) / 1e6;
                draw(
                        sheet,
                        cellW * (v + 1),
                        y,
                        cellW,
                        cellH,
                        m,
                        baked,
                        w,
                        h,
                        tints(m, f, plan, false, variants[v][0], variants[v][1]));
                g.drawString(
                        String.format(
                                Locale.ROOT, "стало: износ %d, узор %d (%.0f мс)", variants[v][0], variants[v][1], ms),
                        cellW * (v + 1) + 6,
                        y + 14);
            }
        }
        g.dispose();
        ImageIO.write(sheet, "png", new File(args[4]));
        System.out.println("→ " + args[4]);
    }

    /** Вершинный цвет кубиков: {@code all} — прежний путь (все крашеные), иначе только оставшиеся на цвете кубика. */
    private static float[][] tints(Model m, GunFinish f, FinishBake.Plan plan, boolean all, int wear, int seed) {
        float[][] out = new float[m.mats.size()][];
        for (int c = 0; c < out.length; c++) {
            if (!GunParts.paints(f, m.mats.get(c))) continue;
            if (!all && plan.modes[c] != FinishBake.Mode.TINT) continue;
            double[] b = m.boxes.get(c);
            double min = Math.min(b[3] - b[0], Math.min(b[4] - b[1], b[5] - b[2]));
            GunFinish.CubeTint t = f.cube((b[0] + b[3]) / 2, (b[1] + b[4]) / 2, (b[2] + b[5]) / 2, min, 0, wear, seed);
            out[c] = new float[] {t.r(), t.g(), t.b()};
        }
        return out;
    }

    private static void masks(Model m, GunFinish f, int w, int h, int[] src, BitSet paint, BitSet keep, float[] lum) {
        Map<Integer, List<Quad>> byCube = new HashMap<>();
        for (Quad q : m.quads)
            byCube.computeIfAbsent(q.cube, k -> new ArrayList<>()).add(q);
        for (Map.Entry<Integer, List<Quad>> e : byCube.entrySet()) {
            boolean painted = GunParts.paints(f, m.mats.get(e.getKey()));
            double sum = 0;
            int n = 0;
            List<Integer> px = new ArrayList<>();
            for (Quad q : e.getValue()) {
                int[] r = rect(q.uv, w, h);
                for (int y = r[1]; y < r[3]; y++) {
                    for (int x = r[0]; x < r[2]; x++) {
                        int k = y * w + x;
                        (painted ? paint : keep).set(k);
                        if (painted && (src[k] >>> 24) >= 16) {
                            sum += GunFinish.luminance(src[k]);
                            n++;
                            px.add(k);
                        }
                    }
                }
            }
            if (n > 0) for (int k : px) lum[k] = (float) (sum / n);
        }
        paint.andNot(keep);
    }

    private static int[] rect(float[] uv, int w, int h) {
        float u0 = 9e9F, v0 = 9e9F, u1 = -9e9F, v1 = -9e9F;
        for (int i = 0; i < 4; i++) {
            u0 = Math.min(u0, uv[i * 2]);
            u1 = Math.max(u1, uv[i * 2]);
            v0 = Math.min(v0, uv[i * 2 + 1]);
            v1 = Math.max(v1, uv[i * 2 + 1]);
        }
        return new int[] {
            Math.max(0, (int) Math.floor(u0 * w)),
            Math.max(0, (int) Math.floor(v0 * h)),
            Math.min(w, (int) Math.ceil(u1 * w)),
            Math.min(h, (int) Math.ceil(v1 * h))
        };
    }

    // ---------------------------------------------------------------- модель Bedrock

    private static final class Bone {
        String name, parent;
        double[] pivot = new double[3], rot = new double[3];
        JsonArray cubes;
        double[][] mat; // 3×4, система модели
    }

    private static Model load(Path geo, int[] src, int w, int h, Map<String, Material> manual) throws Exception {
        JsonObject root = JsonParser.parseString(Files.readString(geo, StandardCharsets.UTF_8))
                .getAsJsonObject();
        JsonObject g = null;
        if (root.has("minecraft:geometry"))
            g = root.getAsJsonArray("minecraft:geometry").get(0).getAsJsonObject();
        else
            for (Map.Entry<String, JsonElement> e : root.entrySet())
                if (e.getValue().isJsonObject()
                        && e.getValue().getAsJsonObject().has("bones"))
                    g = e.getValue().getAsJsonObject();
        if (g == null) throw new IllegalArgumentException("нет геометрии в " + geo);
        Model m = new Model();
        JsonObject d = g.has("description") ? g.getAsJsonObject("description") : g;
        m.texW = d.has("texture_width")
                ? d.get("texture_width").getAsInt()
                : d.get("texturewidth").getAsInt();
        m.texH = d.has("texture_height")
                ? d.get("texture_height").getAsInt()
                : d.get("textureheight").getAsInt();
        Map<String, Bone> bones = new java.util.LinkedHashMap<>();
        for (JsonElement be : g.getAsJsonArray("bones")) {
            JsonObject bo = be.getAsJsonObject();
            Bone b = new Bone();
            b.name = bo.get("name").getAsString();
            b.parent = bo.has("parent") ? bo.get("parent").getAsString() : null;
            if (bo.has("pivot")) b.pivot = vec(bo.getAsJsonArray("pivot"));
            if (bo.has("rotation")) b.rot = vec(bo.getAsJsonArray("rotation"));
            b.cubes = bo.has("cubes") ? bo.getAsJsonArray("cubes") : null;
            bones.put(b.name, b);
        }
        for (Bone b : bones.values()) {
            if (b.cubes == null) continue;
            List<String> path = new ArrayList<>();
            for (Bone x = b; x != null; x = x.parent == null ? null : bones.get(x.parent)) path.add(x.name);
            GunParts.Role role = GunParts.role(path);
            if (GunParts.hiddenVariant(path) || hiddenInPreview(path) || role == GunParts.Role.SKIP) continue;
            Material forced = GunParts.override(manual, path);
            double[][] bm = matrix(b, bones);
            List<GunParts.Cube> cs = new ArrayList<>();
            List<List<Quad>> qs = new ArrayList<>();
            for (JsonElement ce : b.cubes) {
                JsonObject c = ce.getAsJsonObject();
                if (!c.has("origin") || !c.has("size")) continue;
                double[] o = vec(c.getAsJsonArray("origin")), s = vec(c.getAsJsonArray("size"));
                double inf = c.has("inflate") ? c.get("inflate").getAsDouble() : 0;
                double[][] cm = bm;
                if (c.has("rotation")) {
                    double[] cp = c.has("pivot") ? vec(c.getAsJsonArray("pivot")) : new double[3];
                    cm = mul(bm, around(cp, vec(c.getAsJsonArray("rotation"))));
                }
                List<Quad> quads = quads(o, s, inf, c.get("uv"), m.texW, m.texH, cm);
                int wood = 0, opaque = 0;
                for (Quad q : quads) {
                    int[] r = rect(q.uv, w, h);
                    for (int y = r[1]; y < r[3]; y++) {
                        for (int x = r[0]; x < r[2]; x++) {
                            int p = src[y * w + x];
                            if ((p >>> 24) < 16) continue;
                            opaque++;
                            if (GunParts.woodPixel(p)) wood++;
                        }
                    }
                }
                cs.add(new GunParts.Cube(o[0], o[1], o[2], o[0] + s[0], o[1] + s[1], o[2] + s[2], wood, opaque));
                qs.add(quads);
            }
            Material[] mats = new Material[cs.size()];
            boolean[] amb = new boolean[cs.size()];
            for (int i = 0; i < cs.size(); i++) {
                mats[i] = forced != null ? forced : GunParts.decide(role, cs.get(i));
                amb[i] = forced == null && GunParts.ambiguous(role, cs.get(i));
            }
            GunParts.smooth(cs, mats, amb);
            for (int i = 0; i < cs.size(); i++) {
                int id = m.mats.size();
                m.mats.add(GunParts.finalMaterial(mats[i], forced, role, manual));
                double[] box = {1e9, 1e9, 1e9, -1e9, -1e9, -1e9};
                for (Quad q : qs.get(i)) {
                    m.quads.add(new Quad(id, q.pos, q.uv));
                    for (int v = 0; v < 4; v++) {
                        for (int a = 0; a < 3; a++) {
                            box[a] = Math.min(box[a], q.pos[v * 3 + a]);
                            box[a + 3] = Math.max(box[a + 3], q.pos[v * 3 + a]);
                        }
                    }
                }
                m.boxes.add(box);
            }
        }
        return m;
    }

    /** Кости, которые TaCZ по умолчанию не рисует (тактическое цевьё, сложенные прицелы, крепления насадок). */
    private static boolean hiddenInPreview(List<String> path) {
        for (String b : path) {
            String n = b.toLowerCase(Locale.ROOT);
            if (n.contains("tactical") || n.contains("folded") || n.equals("mount") || n.contains("_adapter"))
                return true;
        }
        return false;
    }

    private static double[] vec(JsonArray a) {
        return new double[] {
            a.get(0).getAsDouble(), a.get(1).getAsDouble(), a.get(2).getAsDouble()
        };
    }

    private static double[][] matrix(Bone b, Map<String, Bone> bones) {
        if (b.mat != null) return b.mat;
        double[][] own = around(b.pivot, b.rot);
        Bone p = b.parent == null ? null : bones.get(b.parent);
        b.mat = p == null ? own : mul(matrix(p, bones), own);
        return b.mat;
    }

    /** Поворот вокруг точки (градусы Bedrock: X и Y с обратным знаком, порядок Z·Y·X). */
    private static double[][] around(double[] pivot, double[] deg) {
        double rx = Math.toRadians(-deg[0]), ry = Math.toRadians(-deg[1]), rz = Math.toRadians(deg[2]);
        double cx = Math.cos(rx), sx = Math.sin(rx), cy = Math.cos(ry), sy = Math.sin(ry);
        double cz = Math.cos(rz), sz = Math.sin(rz);
        double[][] r = {
            {cz * cy, cz * sy * sx - sz * cx, cz * sy * cx + sz * sx, 0},
            {sz * cy, sz * sy * sx + cz * cx, sz * sy * cx - cz * sx, 0},
            {-sy, cy * sx, cy * cx, 0}
        };
        for (int i = 0; i < 3; i++) r[i][3] = pivot[i] - (r[i][0] * pivot[0] + r[i][1] * pivot[1] + r[i][2] * pivot[2]);
        return r;
    }

    private static double[][] mul(double[][] a, double[][] b) {
        double[][] o = new double[3][4];
        for (int i = 0; i < 3; i++) {
            for (int j = 0; j < 4; j++)
                o[i][j] = a[i][0] * b[0][j] + a[i][1] * b[1][j] + a[i][2] * b[2][j] + (j == 3 ? a[i][3] : 0);
        }
        return o;
    }

    private static List<Quad> quads(
            double[] o, double[] s, double inf, JsonElement uv, int tw, int th, double[][] mat) {
        double x0 = o[0] - inf, y0 = o[1] - inf, z0 = o[2] - inf;
        double x1 = o[0] + s[0] + inf, y1 = o[1] + s[1] + inf, z1 = o[2] + s[2] + inf;
        List<Quad> out = new ArrayList<>();
        // грань: имя, v0 (s=0,t=0), v1 (s=1), v3 (t=1)
        Object[][] faces = {
            {"north", new double[] {x1, y1, z0}, new double[] {x0, y1, z0}, new double[] {x1, y0, z0}},
            {"south", new double[] {x0, y1, z1}, new double[] {x1, y1, z1}, new double[] {x0, y0, z1}},
            {"east", new double[] {x1, y1, z1}, new double[] {x1, y1, z0}, new double[] {x1, y0, z1}},
            {"west", new double[] {x0, y1, z0}, new double[] {x0, y1, z1}, new double[] {x0, y0, z0}},
            {"up", new double[] {x0, y1, z0}, new double[] {x1, y1, z0}, new double[] {x0, y1, z1}},
            {"down", new double[] {x0, y0, z1}, new double[] {x1, y0, z1}, new double[] {x0, y0, z0}},
        };
        double dx = Math.floor(s[0]), dy = Math.floor(s[1]), dz = Math.floor(s[2]);
        for (Object[] f : faces) {
            String name = (String) f[0];
            double u, v, fw, fh;
            if (uv != null && uv.isJsonObject()) {
                JsonObject fo = uv.getAsJsonObject();
                if (!fo.has(name)) continue;
                JsonObject one = fo.getAsJsonObject(name);
                JsonArray a = one.getAsJsonArray("uv");
                u = a.get(0).getAsDouble();
                v = a.get(1).getAsDouble();
                JsonArray sz = one.has("uv_size") ? one.getAsJsonArray("uv_size") : null;
                fw = sz == null ? 0 : sz.get(0).getAsDouble();
                fh = sz == null ? 0 : sz.get(1).getAsDouble();
            } else {
                double bu = uv == null ? 0 : uv.getAsJsonArray().get(0).getAsDouble();
                double bv = uv == null ? 0 : uv.getAsJsonArray().get(1).getAsDouble();
                switch (name) {
                    case "east" -> {
                        u = bu;
                        v = bv + dz;
                        fw = dz;
                        fh = dy;
                    }
                    case "north" -> {
                        u = bu + dz;
                        v = bv + dz;
                        fw = dx;
                        fh = dy;
                    }
                    case "west" -> {
                        u = bu + dz + dx;
                        v = bv + dz;
                        fw = dz;
                        fh = dy;
                    }
                    case "south" -> {
                        u = bu + dz + dx + dz;
                        v = bv + dz;
                        fw = dx;
                        fh = dy;
                    }
                    case "up" -> {
                        u = bu + dz;
                        v = bv;
                        fw = dx;
                        fh = dz;
                    }
                    default -> {
                        u = bu + dz + dx;
                        v = bv;
                        fw = dx;
                        fh = dz;
                    }
                }
            }
            double[] a = (double[]) f[1], b = (double[]) f[2], d = (double[]) f[3];
            double[] c = {b[0] + d[0] - a[0], b[1] + d[1] - a[1], b[2] + d[2] - a[2]};
            float[] pos = new float[12];
            double[][] vs = {a, b, c, d};
            for (int i = 0; i < 4; i++) {
                for (int k = 0; k < 3; k++)
                    pos[i * 3 + k] =
                            (float) (mat[k][0] * vs[i][0] + mat[k][1] * vs[i][1] + mat[k][2] * vs[i][2] + mat[k][3]);
            }
            float fu0 = (float) (u / tw),
                    fv0 = (float) (v / th),
                    fu1 = (float) ((u + fw) / tw),
                    fv1 = (float) ((v + fh) / th);
            out.add(new Quad(-1, pos, new float[] {fu0, fv0, fu1, fv0, fu1, fv1, fu0, fv1}));
        }
        return out;
    }

    // ---------------------------------------------------------------- растеризатор

    /** Два вида в ячейке: сбоку (сверху) и три четверти (снизу). */
    private static void draw(
            BufferedImage img, int ox, int oy, int cw, int ch, Model m, int[] tex, int tw, int th, float[][] tint) {
        double[] b = {1e9, 1e9, 1e9, -1e9, -1e9, -1e9};
        for (double[] x : m.boxes) {
            for (int a = 0; a < 3; a++) {
                b[a] = Math.min(b[a], x[a]);
                b[a + 3] = Math.max(b[a + 3], x[a + 3]);
            }
        }
        // вынесенные далеко детали (позиции насадок, запасные варианты) кадр не раздувают: высота — вокруг медианы
        double[] ys =
                m.boxes.stream().mapToDouble(x -> (x[1] + x[4]) / 2).sorted().toArray();
        double med = ys.length == 0 ? 0 : ys[ys.length / 2], zl = Math.max(b[5] - b[2], 1);
        b[1] = Math.max(b[1], med - 0.28 * zl);
        b[4] = Math.min(b[4], med + 0.22 * zl);
        double len = zl, scale = (cw - 40) / len;
        scale = Math.min(scale, (ch / 2.0 - 24) / Math.max(1, b[4] - b[1]));
        view(img, ox, oy + 16, cw, ch / 2 - 8, m, tex, tw, th, tint, b, scale, 0, 0);
        view(img, ox, oy + ch / 2 + 8, cw, ch / 2 - 8, m, tex, tw, th, tint, b, scale * 0.8, 35, 22);
    }

    private static void view(
            BufferedImage img,
            int ox,
            int oy,
            int cw,
            int ch,
            Model m,
            int[] tex,
            int tw,
            int th,
            float[][] tint,
            double[] b,
            double scale,
            double yawDeg,
            double pitchDeg) {
        double yaw = Math.toRadians(yawDeg), pitch = Math.toRadians(pitchDeg);
        double cyw = Math.cos(yaw), syw = Math.sin(yaw), cp = Math.cos(pitch), sp = Math.sin(pitch);
        double mx = (b[0] + b[3]) / 2, my = (b[1] + b[4]) / 2, mz = (b[2] + b[5]) / 2;
        float[] depth = new float[cw * ch];
        java.util.Arrays.fill(depth, -1e9F);
        for (Quad q : m.quads) {
            double[][] p = new double[4][3];
            for (int i = 0; i < 4; i++) {
                double x = q.pos[i * 3] - mx, y = q.pos[i * 3 + 1] - my, z = q.pos[i * 3 + 2] - mz;
                // камера смотрит вдоль −X; yaw вокруг Y, pitch вокруг оси экрана
                double sx = z * cyw + x * syw, dz = x * cyw - z * syw;
                double sy = y * cp - dz * sp, dd = dz * cp + y * sp;
                p[i][0] = cw / 2.0 + sx * scale;
                p[i][1] = ch / 2.0 - sy * scale;
                p[i][2] = dd;
            }
            // освещение по нормали в экранных координатах
            double ax = p[1][0] - p[0][0], ay = p[1][1] - p[0][1], az = p[1][2] - p[0][2];
            double bx = p[3][0] - p[0][0], by = p[3][1] - p[0][1], bz = p[3][2] - p[0][2];
            double nx = ay * bz - az * by, ny = az * bx - ax * bz, nz = ax * by - ay * bx;
            double nl = Math.sqrt(nx * nx + ny * ny + nz * nz);
            if (nl < 1e-9) continue;
            double facing = Math.abs(nz / nl), top = Math.abs(ny / nl);
            float light = (float) Math.min(1, 0.55 + 0.35 * facing + 0.25 * top);
            float[] t = tint == null ? null : tint[q.cube];
            tri(img, ox, oy, cw, ch, depth, p, q.uv, 0, 1, 2, tex, tw, th, t, light);
            tri(img, ox, oy, cw, ch, depth, p, q.uv, 0, 2, 3, tex, tw, th, t, light);
        }
    }

    private static void tri(
            BufferedImage img,
            int ox,
            int oy,
            int cw,
            int ch,
            float[] depth,
            double[][] p,
            float[] uv,
            int i0,
            int i1,
            int i2,
            int[] tex,
            int tw,
            int th,
            float[] tint,
            float light) {
        double x0 = p[i0][0], y0 = p[i0][1], x1 = p[i1][0], y1 = p[i1][1], x2 = p[i2][0], y2 = p[i2][1];
        double area = (x1 - x0) * (y2 - y0) - (x2 - x0) * (y1 - y0);
        if (Math.abs(area) < 1e-9) return;
        int minX = (int) Math.max(0, Math.floor(Math.min(x0, Math.min(x1, x2))));
        int maxX = (int) Math.min(cw - 1, Math.ceil(Math.max(x0, Math.max(x1, x2))));
        int minY = (int) Math.max(0, Math.floor(Math.min(y0, Math.min(y1, y2))));
        int maxY = (int) Math.min(ch - 1, Math.ceil(Math.max(y0, Math.max(y1, y2))));
        for (int y = minY; y <= maxY; y++) {
            for (int x = minX; x <= maxX; x++) {
                double px = x + 0.5, py = y + 0.5;
                double w0 = ((x1 - px) * (y2 - py) - (x2 - px) * (y1 - py)) / area;
                double w1 = ((x2 - px) * (y0 - py) - (x0 - px) * (y2 - py)) / area;
                double w2 = 1 - w0 - w1;
                if (w0 < -1e-6 || w1 < -1e-6 || w2 < -1e-6) continue;
                float d = (float) (w0 * p[i0][2] + w1 * p[i1][2] + w2 * p[i2][2]);
                int k = y * cw + x;
                if (d <= depth[k]) continue;
                double u = w0 * uv[i0 * 2] + w1 * uv[i1 * 2] + w2 * uv[i2 * 2];
                double v = w0 * uv[i0 * 2 + 1] + w1 * uv[i1 * 2 + 1] + w2 * uv[i2 * 2 + 1];
                int tx = Math.max(0, Math.min(tw - 1, (int) Math.floor(u * tw)));
                int ty = Math.max(0, Math.min(th - 1, (int) Math.floor(v * th)));
                int c = tex[ty * tw + tx];
                if ((c >>> 24) < 128) continue;
                depth[k] = d;
                float r = ((c >> 16) & 0xFF) * light, g = ((c >> 8) & 0xFF) * light, bl = (c & 0xFF) * light;
                if (tint != null) {
                    r *= tint[0];
                    g *= tint[1];
                    bl *= tint[2];
                }
                img.setRGB(ox + x, oy + y, ((int) r << 16) | ((int) g << 8) | (int) bl);
            }
        }
    }
}
