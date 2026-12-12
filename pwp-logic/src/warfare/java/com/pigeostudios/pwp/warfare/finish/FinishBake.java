package com.pigeostudios.pwp.warfare.finish;

import com.pwp.api.cosmetics.GunFinish;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Запекание отделки ствола в его текстуру по текселям (docs/COSMETICS_DESIGN.md): для каждого пикселя текстуры
 * известна грань кубика, которая его показывает, а значит и точка модели — узор ({@link GunFinish#texel}) считается в
 * системе модели и ложится непрерывно через грани, кубики и кости, с разрешением текстуры, а не «кубик — один цвет».
 * Подмена одной текстуры: шейдеры не нужны, шейдер-паки (Oculus) видят обычную текстуру.
 *
 * <p>Не у всякого кубика это возможно. У «палитровых» моделей грань показывает пятнышко в пару пикселей, общее для
 * десятков кубиков — запекать нечего. Поэтому у кубика один из трёх режимов ({@link Mode}): {@code BAKED} — узор в его
 * текселях; {@code TINT} — тексели серые, цвет даёт вершинный цвет кубика (прежний путь, {@link GunFinish#cube});
 * {@code FOLLOW} — развёртка редкая (фаски, мелочь): запекается грубо по своим граням там, где тексель не занят плотным
 * кубиком, остальное показывает чужое запечённое (вершинный цвет не трогаем). Режим зависит только от модели и размера
 * текстуры, не от отделки.
 *
 * <p>Чистая логика: грани приходят уже в системе модели (смещения и повороты костей применил клиент).
 */
public final class FinishBake {
    private FinishBake() {}

    /** Ниже этой плотности (текселей на квадратную единицу модели) кубик не запекается. */
    public static final double MIN_DENSITY = 0.6;
    /** И меньше стольких своих текселей — тоже. */
    public static final int MIN_TEXELS = 4;

    public enum Mode {
        /** Тексели серые, цвет — вершинный цвет кубика. */
        TINT,
        /** Узор запечён в тексели кубика. */
        BAKED,
        /** Показывает запечённые тексели соседей; вершинный цвет не трогаем. */
        FOLLOW
    }

    /**
     * Грань кубика: 4 вершины по кругу. {@code pos} — 12 чисел (x, y, z на вершину, единицы модели, система модели),
     * {@code uv} — 8 чисел (u, v на вершину, доли текстуры 0..1).
     */
    public record Face(int cube, float[] pos, float[] uv) {}

    /** План запекания модели под текстуру w×h. */
    public static final class Plan {
        public final int w, h;
        /** Режим каждого кубика (индекс — как в {@link Face#cube}). */
        public final Mode[] modes;
        /** Тексель → индекс грани-владельца или −1. */
        final int[] owner;

        final Fm[] faces;
        /** Самая тонкая сторона кубика (единицы модели). */
        final double[] minSide;

        Plan(int w, int h, Mode[] modes, int[] owner, Fm[] faces, double[] minSide) {
            this.w = w;
            this.h = h;
            this.modes = modes;
            this.owner = owner;
            this.faces = faces;
            this.minSide = minSide;
        }

        /** Сколько кубиков в режиме {@code m}. */
        public int count(Mode m) {
            int n = 0;
            for (Mode x : modes) if (x == m) n++;
            return n;
        }

        /** Доля запечённых кубиков среди всех (для диагностики в логе). */
        public double bakedShare() {
            return modes.length == 0 ? 0 : count(Mode.BAKED) / (double) modes.length;
        }

        /** Есть ли у текселя грань-владелец (узор будет запечён). */
        public boolean owned(int k) {
            return owner[k] >= 0;
        }
    }

    /** Грань в удобном для запекания виде. */
    static final class Fm {
        int cube;
        // точка модели = p0 + s·e1 + t·e2
        double p0x, p0y, p0z, e1x, e1y, e1z, e2x, e2y, e2z;
        // s = ((px,py) − uv0)·su, t = …·tu (тексели)
        double u0, v0, sux, suy, tux, tuy;
        double len1, len2, area;
        // открытые кромки: s = 0, s = 1, t = 0, t = 1
        boolean x0, x1, y0, y1;
        int bx0, by0, bx1, by1;
        boolean valid;
    }

    /**
     * План для модели: {@code cubes} — число кубиков, {@code skip[c]} — кубик служебный (не красится никогда и в
     * запекании не участвует).
     */
    public static Plan plan(int w, int h, int cubes, boolean[] skip, List<Face> faceList) {
        Fm[] faces = new Fm[faceList.size()];
        double[] area = new double[cubes];
        double[][] box = new double[cubes][];
        for (int i = 0; i < faces.length; i++) {
            Face f = faceList.get(i);
            Fm m = faces[i] = toFm(f, w, h);
            if (f.cube() < 0 || f.cube() >= cubes) {
                m.valid = false;
                continue;
            }
            area[f.cube()] += m.area;
            double[] b = box[f.cube()];
            if (b == null) b = box[f.cube()] = new double[] {1e9, 1e9, 1e9, -1e9, -1e9, -1e9};
            for (int v = 0; v < 4; v++) {
                for (int a = 0; a < 3; a++) {
                    double p = f.pos()[v * 3 + a];
                    b[a] = Math.min(b[a], p);
                    b[a + 3] = Math.max(b[a + 3], p);
                }
            }
        }
        double[] minSide = new double[cubes];
        for (int c = 0; c < cubes; c++) {
            double[] b = box[c];
            minSide[c] = b == null ? 0 : Math.min(b[3] - b[0], Math.min(b[4] - b[1], b[5] - b[2]));
        }
        // 1: свои тексели кубиков (центр пикселя внутри грани)
        int[] strong = new int[cubes];
        for (Fm m : faces) {
            if (!m.valid || skip[m.cube]) continue;
            for (int y = m.by0; y < m.by1; y++)
                for (int x = m.bx0; x < m.bx1; x++) if (inside(m, x, y)) strong[m.cube]++;
        }
        Mode[] modes = new Mode[cubes];
        for (int c = 0; c < cubes; c++) {
            boolean dense = !skip[c] && strong[c] >= MIN_TEXELS && area[c] > 0 && strong[c] / area[c] >= MIN_DENSITY;
            modes[c] = dense ? Mode.BAKED : Mode.TINT;
        }
        // 2: владелец текселя — самая большая грань запекаемого кубика, чей центр пикселя внутри
        int[] owner = new int[w * h];
        java.util.Arrays.fill(owner, -1);
        for (int i = 0; i < faces.length; i++) {
            Fm m = faces[i];
            if (!m.valid || modes[m.cube] != Mode.BAKED) continue;
            for (int y = m.by0; y < m.by1; y++) {
                for (int x = m.bx0; x < m.bx1; x++) {
                    if (!inside(m, x, y)) continue;
                    int k = y * w + x;
                    if (owner[k] < 0 || faces[owner[k]].area < m.area) owner[k] = i;
                }
            }
        }
        // 3: кайма — пиксели, которые грань задевает краем: ближайшая точка грани
        for (int i = 0; i < faces.length; i++) {
            Fm m = faces[i];
            if (!m.valid || modes[m.cube] != Mode.BAKED) continue;
            for (int y = m.by0; y < m.by1; y++)
                for (int x = m.bx0; x < m.bx1; x++) if (owner[y * w + x] < 0) owner[y * w + x] = i;
        }
        // 4: кубики без плотной развёртки (тонкие фаски, детали на паре пикселей): их тексели, если ничьи, тоже
        // запекаются — по их же граням, грубо, но в узоре. Серой основы под ними нет: проверка в игре показала
        // светло-серые фаски там, где кубик «шёл за соседями», а часть его текселей оставалась ничьей.
        // На вершинном цвете (TINT) остаётся лишь «палитровый» кубик: большая поверхность на паре пикселей.
        int[] seen = new int[cubes];
        for (int pass = 0; pass < 2; pass++) {
            for (int i = 0; i < faces.length; i++) {
                Fm m = faces[i];
                if (!m.valid || skip[m.cube] || modes[m.cube] == Mode.BAKED) continue;
                if (pass == 1 && modes[m.cube] != Mode.FOLLOW) continue;
                int x0 = m.bx0, y0 = m.by0, x1 = m.bx1, y1 = m.by1;
                if (x1 <= x0 || y1 <= y0) {
                    // вырожденная развёртка: одна точка
                    x0 = Math.max(0, Math.min(w - 1, (int) Math.floor(m.u0)));
                    y0 = Math.max(0, Math.min(h - 1, (int) Math.floor(m.v0)));
                    x1 = x0 + 1;
                    y1 = y0 + 1;
                }
                for (int y = y0; y < y1; y++) {
                    for (int x = x0; x < x1; x++) {
                        int k = y * w + x;
                        if (pass == 0) {
                            seen[m.cube]++;
                        } else if (owner[k] < 0
                                || (modes[faces[owner[k]].cube] != Mode.BAKED && faces[owner[k]].area < m.area)) {
                            owner[k] = i;
                        }
                    }
                }
            }
            if (pass == 0)
                for (int c = 0; c < cubes; c++)
                    if (modes[c] == Mode.TINT && !skip[c] && seen[c] > 0 && !palette(seen[c], area[c]))
                        modes[c] = Mode.FOLLOW;
        }
        edges(faces, modes, box);
        return new Plan(w, h, modes, owner, faces, minSide);
    }

    /**
     * Текстура с запечённой отделкой (ARGB). {@code paint} — пиксели, которые отделка красит (карта материалов);
     * остальные — родные. Пиксель без владельца (кубики на вершинном цвете) — серая основа, как раньше:
     * {@code partLum[k]} — средняя яркость детали (NaN — неизвестна, тогда по диапазону {@code range}).
     */
    public static int[] bake(
            Plan p, int[] src, BitSet paint, float[] partLum, double[] range, GunFinish f, int wearMilli, int seed) {
        int w = p.w, h = p.h;
        int[] out = new int[w * h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int k = y * w + x, px = src[k];
                if (!paint.get(k)) {
                    out[k] = px;
                    continue;
                }
                int o = p.owner[k];
                if (o < 0) {
                    // ничей тексель: его не показывает ни одна грань запекаемого кубика; под кубиком на вершинном
                    // цвете — серая основа, как в прежнем пути
                    out[k] = !Float.isNaN(partLum[k])
                            ? GunFinish.neutralOnPart(px, partLum[k], x, y, w, h, wearMilli)
                            : GunFinish.neutral(px, range[0], range[1], x, y, w, h, wearMilli);
                    continue;
                }
                Fm m = p.faces[o];
                double dx = x + 0.5 - m.u0, dy = y + 0.5 - m.v0;
                double s = clamp01(dx * m.sux + dy * m.suy), t = clamp01(dx * m.tux + dy * m.tuy);
                double mx = m.p0x + s * m.e1x + t * m.e2x;
                double my = m.p0y + s * m.e1y + t * m.e2y;
                double mz = m.p0z + s * m.e1z + t * m.e2z;
                double edge = Double.MAX_VALUE;
                if (m.x0) edge = Math.min(edge, s * m.len1);
                if (m.x1) edge = Math.min(edge, (1 - s) * m.len1);
                if (m.y0) edge = Math.min(edge, t * m.len2);
                if (m.y1) edge = Math.min(edge, (1 - t) * m.len2);
                double detail = Float.isNaN(partLum[k])
                        ? 0.45
                                + 0.55
                                        * clamp01((GunFinish.luminance(px) - range[0])
                                                / Math.max(0.05, range[1] - range[0]))
                        : GunFinish.detailOnPart(px, partLum[k]);
                out[k] = f.texel(mx, my, mz, p.minSide[m.cube], seed, wearMilli, edge, px, detail);
            }
        }
        return out;
    }

    /** «Палитра»: заметная поверхность (от 8 единиц²) на считаных пикселях — запекать нечего, красим вершинным цветом. */
    private static boolean palette(int texels, double area) {
        return area >= 8 && texels < area * 0.1;
    }

    private static double clamp01(double v) {
        return v < 0 ? 0 : v > 1 ? 1 : v;
    }

    private static boolean inside(Fm m, int x, int y) {
        double dx = x + 0.5 - m.u0, dy = y + 0.5 - m.v0;
        double s = dx * m.sux + dy * m.suy, t = dx * m.tux + dy * m.tuy;
        return s >= 0 && s <= 1 && t >= 0 && t <= 1;
    }

    private static Fm toFm(Face f, int w, int h) {
        Fm m = new Fm();
        m.cube = f.cube();
        float[] p = f.pos(), uv = f.uv();
        if (p == null || uv == null || p.length < 12 || uv.length < 8) return m;
        m.p0x = p[0];
        m.p0y = p[1];
        m.p0z = p[2];
        m.e1x = p[3] - p[0];
        m.e1y = p[4] - p[1];
        m.e1z = p[5] - p[2];
        m.e2x = p[9] - p[0];
        m.e2y = p[10] - p[1];
        m.e2z = p[11] - p[2];
        m.len1 = Math.sqrt(m.e1x * m.e1x + m.e1y * m.e1y + m.e1z * m.e1z);
        m.len2 = Math.sqrt(m.e2x * m.e2x + m.e2y * m.e2y + m.e2z * m.e2z);
        double cx = m.e1y * m.e2z - m.e1z * m.e2y,
                cy = m.e1z * m.e2x - m.e1x * m.e2z,
                cz = m.e1x * m.e2y - m.e1y * m.e2x;
        m.area = Math.sqrt(cx * cx + cy * cy + cz * cz);
        m.u0 = uv[0] * w;
        m.v0 = uv[1] * h;
        double ax = uv[2] * w - m.u0, ay = uv[3] * h - m.v0, bx = uv[6] * w - m.u0, by = uv[7] * h - m.v0;
        double umin = Double.MAX_VALUE, vmin = Double.MAX_VALUE, umax = -Double.MAX_VALUE, vmax = -Double.MAX_VALUE;
        for (int v = 0; v < 4; v++) {
            umin = Math.min(umin, uv[v * 2] * w);
            umax = Math.max(umax, uv[v * 2] * w);
            vmin = Math.min(vmin, uv[v * 2 + 1] * h);
            vmax = Math.max(vmax, uv[v * 2 + 1] * h);
        }
        m.bx0 = Math.max(0, (int) Math.floor(umin));
        m.by0 = Math.max(0, (int) Math.floor(vmin));
        m.bx1 = Math.min(w, (int) Math.ceil(umax));
        m.by1 = Math.min(h, (int) Math.ceil(vmax));
        // обратное отображение пикселя в (s, t): развёртка грани — параллелограмм со сторонами a и b
        double det = ax * by - ay * bx;
        if (Math.abs(det) < 1e-9) {
            // вырождена в линию или точку: своих текселей нет
            m.sux = m.suy = m.tux = m.tuy = 0;
            m.u0 = (umin + umax) / 2;
            m.v0 = (vmin + vmax) / 2;
            m.valid = true;
            m.sux = Double.NaN;
            return m;
        }
        m.sux = by / det;
        m.suy = -bx / det;
        m.tux = -ay / det;
        m.tuy = ax / det;
        m.valid = true;
        return m;
    }

    // ---------------------------------------------------------------- открытые кромки

    /** Сторона ячейки сетки поиска соседей (единицы модели). */
    private static final double CELL = 4;

    /**
     * Какие кромки граней открыты: за кромкой нет продолжения поверхности (другого кубика вровень) и нет стенки
     * (внутренний угол). Только на открытых кромках краска стирается первой — иначе каждая стыковка кубиков на ровной
     * стенке дала бы полосу сколов.
     */
    private static void edges(Fm[] faces, Mode[] modes, double[][] box) {
        Map<Long, List<Integer>> grid = new HashMap<>();
        for (int c = 0; c < box.length; c++) {
            double[] b = box[c];
            if (b == null) continue;
            // очень большие кубики не раскладываем по тысячам ячеек — проверяем их отдельно
            for (int ix = cell(b[0]); ix <= cell(b[3]); ix++)
                for (int iy = cell(b[1]); iy <= cell(b[4]); iy++)
                    for (int iz = cell(b[2]); iz <= cell(b[5]); iz++)
                        grid.computeIfAbsent(key(ix, iy, iz), k -> new ArrayList<>(4))
                                .add(c);
        }
        for (Fm m : faces) {
            if (!m.valid || Double.isNaN(m.sux) || modes[m.cube] != Mode.BAKED || m.len1 < 1e-6 || m.len2 < 1e-6)
                continue;
            double[] b = box[m.cube];
            // нормаль наружу: от центра кубика
            double nx = m.e1y * m.e2z - m.e1z * m.e2y,
                    ny = m.e1z * m.e2x - m.e1x * m.e2z,
                    nz = m.e1x * m.e2y - m.e1y * m.e2x;
            double nl = Math.sqrt(nx * nx + ny * ny + nz * nz);
            if (nl < 1e-9) continue;
            nx /= nl;
            ny /= nl;
            nz /= nl;
            double fcx = m.p0x + (m.e1x + m.e2x) / 2,
                    fcy = m.p0y + (m.e1y + m.e2y) / 2,
                    fcz = m.p0z + (m.e1z + m.e2z) / 2;
            double ccx = (b[0] + b[3]) / 2, ccy = (b[1] + b[4]) / 2, ccz = (b[2] + b[5]) / 2;
            if ((fcx - ccx) * nx + (fcy - ccy) * ny + (fcz - ccz) * nz < 0) {
                nx = -nx;
                ny = -ny;
                nz = -nz;
            }
            m.x0 = open(grid, box, m, 0, 0.5, -1, 0, nx, ny, nz);
            m.x1 = open(grid, box, m, 1, 0.5, 1, 0, nx, ny, nz);
            m.y0 = open(grid, box, m, 0.5, 0, 0, -1, nx, ny, nz);
            m.y1 = open(grid, box, m, 0.5, 1, 0, 1, nx, ny, nz);
        }
    }

    /** Кромка открыта: сразу за ней нет чужого кубика ни под поверхностью (продолжение), ни над ней (стенка). */
    private static boolean open(
            Map<Long, List<Integer>> grid,
            double[][] box,
            Fm m,
            double s,
            double t,
            int ds,
            int dt,
            double nx,
            double ny,
            double nz) {
        double out = 0.3;
        double ox = (ds * m.e1x / m.len1 + dt * m.e2x / m.len2) * out;
        double oy = (ds * m.e1y / m.len1 + dt * m.e2y / m.len2) * out;
        double oz = (ds * m.e1z / m.len1 + dt * m.e2z / m.len2) * out;
        double px = m.p0x + s * m.e1x + t * m.e2x + ox;
        double py = m.p0y + s * m.e1y + t * m.e2y + oy;
        double pz = m.p0z + s * m.e1z + t * m.e2z + oz;
        double d = 0.2;
        return !occupied(grid, box, m.cube, px - nx * d, py - ny * d, pz - nz * d)
                && !occupied(grid, box, m.cube, px + nx * d, py + ny * d, pz + nz * d);
    }

    private static boolean occupied(
            Map<Long, List<Integer>> grid, double[][] box, int self, double x, double y, double z) {
        List<Integer> in = grid.get(key(cell(x), cell(y), cell(z)));
        if (in == null) return false;
        for (int c : in) {
            if (c == self) continue;
            double[] b = box[c];
            if (x >= b[0] && x <= b[3] && y >= b[1] && y <= b[4] && z >= b[2] && z <= b[5]) return true;
        }
        return false;
    }

    private static int cell(double v) {
        return (int) Math.floor(v / CELL);
    }

    private static long key(int x, int y, int z) {
        return ((x & 0x1FFFFFL) << 42) | ((y & 0x1FFFFFL) << 21) | (z & 0x1FFFFFL);
    }
}
