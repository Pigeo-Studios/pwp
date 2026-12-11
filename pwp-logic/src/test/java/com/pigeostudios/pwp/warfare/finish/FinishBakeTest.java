package com.pigeostudios.pwp.warfare.finish;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pigeostudios.pwp.warfare.finish.FinishBake.Face;
import com.pigeostudios.pwp.warfare.finish.FinishBake.Mode;
import com.pigeostudios.pwp.warfare.finish.FinishBake.Plan;
import com.pwp.api.cosmetics.GunFinish;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import org.junit.jupiter.api.Test;

class FinishBakeTest {
    private static final int W = 64, H = 64;

    /**
     * Шесть граней коробки; грань {@code i} развёрнута в прямоугольник {@code rects[i]} = {u, v, ширина, высота}
     * (пиксели). Порядок граней: −X, +X, −Y, +Y, −Z, +Z.
     */
    private static void box(List<Face> out, int cube, double[] b, int[][] rects) {
        double x0 = b[0], y0 = b[1], z0 = b[2], x1 = b[3], y1 = b[4], z1 = b[5];
        double[][][] quads = {
            {{x0, y1, z0}, {x0, y1, z1}, {x0, y0, z1}, {x0, y0, z0}},
            {{x1, y1, z1}, {x1, y1, z0}, {x1, y0, z0}, {x1, y0, z1}},
            {{x0, y0, z1}, {x1, y0, z1}, {x1, y0, z0}, {x0, y0, z0}},
            {{x0, y1, z0}, {x1, y1, z0}, {x1, y1, z1}, {x0, y1, z1}},
            {{x1, y1, z0}, {x0, y1, z0}, {x0, y0, z0}, {x1, y0, z0}},
            {{x0, y1, z1}, {x1, y1, z1}, {x1, y0, z1}, {x0, y0, z1}},
        };
        for (int i = 0; i < 6; i++) {
            int[] r = rects[i];
            float[] pos = new float[12];
            for (int v = 0; v < 4; v++) for (int a = 0; a < 3; a++) pos[v * 3 + a] = (float) quads[i][v][a];
            float u0 = r[0] / (float) W,
                    v0 = r[1] / (float) H,
                    u1 = (r[0] + r[2]) / (float) W,
                    v1 = (r[1] + r[3]) / (float) H;
            out.add(new Face(cube, pos, new float[] {u0, v0, u1, v0, u1, v1, u0, v1}));
        }
    }

    /** Развёртка без перекрытий: грани в ряд, каждая size×size пикселей, начиная с (u, v). */
    private static int[][] strip(int u, int v, int size) {
        int[][] r = new int[6][];
        for (int i = 0; i < 6; i++) r[i] = new int[] {u + i * size, v, size, size};
        return r;
    }

    private static int[] grey() {
        int[] src = new int[W * H];
        java.util.Arrays.fill(src, 0xFF808080);
        return src;
    }

    private static BitSet all() {
        BitSet b = new BitSet(W * H);
        b.set(0, W * H);
        return b;
    }

    private static float[] lum() {
        float[] l = new float[W * H];
        java.util.Arrays.fill(l, 0.5F);
        return l;
    }

    private static int[] bake(Plan p, GunFinish f, int wear, int seed) {
        return FinishBake.bake(p, grey(), all(), lum(), new double[] {0, 1}, f, wear, seed);
    }

    @Test
    void denseCubeIsBakedAndPatternComesFromModelSpace() {
        List<Face> faces = new ArrayList<>();
        box(faces, 0, new double[] {0, 0, 0, 8, 8, 8}, strip(0, 0, 8));
        Plan p = FinishBake.plan(W, H, 1, new boolean[1], faces);
        assertEquals(Mode.BAKED, p.modes[0]);
        int[] out = bake(p, GunFinish.SUNSET, 0, 0);
        // грань +X (вторая в ряду): пиксель (8 + i, j) — точка модели (8, 8 − j − 0,5, 8 − i − 0,5)
        for (int i = 0; i < 8; i++) {
            for (int j = 0; j < 8; j++) {
                int want = GunFinish.SUNSET.texel(
                        8, 8 - (j + 0.5), 8 - (i + 0.5), 8, 0, 0, Double.MAX_VALUE, 0xFF808080, 1.0);
                // светотень детали: пиксель равен средней яркости → множитель PAINT_TONE
                int got = out[j * W + 8 + i];
                assertEquals((want >> 16) & 0xFF, Math.round(((got >> 16) & 0xFF) / GunFinish.PAINT_TONE), 3);
            }
        }
        assertTrue(p.owner[40 * W + 40] < 0, "пиксель вне граней — без хозяина");
    }

    @Test
    void patternIsContinuousAcrossCubesAndFaces() {
        // два кубика встык по Z: у общей кромки цвета совпадают (узор считается по точке модели, а не по развёртке)
        List<Face> faces = new ArrayList<>();
        box(faces, 0, new double[] {0, 0, 0, 4, 8, 8}, strip(0, 0, 8));
        box(faces, 1, new double[] {0, 0, 8, 4, 8, 16}, strip(0, 16, 8));
        Plan p = FinishBake.plan(W, H, 2, new boolean[2], faces);
        int[] out = bake(p, GunFinish.SUNSET, 0, 0);
        // грань −X: у кубика 0 Z растёт слева направо, последний столбец — z≈7,5; у кубика 1 первый столбец — z≈8,5
        int same = 0;
        for (int j = 0; j < 8; j++) {
            int a = out[j * W + 7], b = out[(16 + j) * W];
            if (Math.abs(((a >> 16) & 0xFF) - ((b >> 16) & 0xFF)) < 12) same++;
        }
        assertTrue(same >= 7, "шов между кубиками не виден: " + same);
    }

    @Test
    void paletteCubeStaysOnVertexTint() {
        // «палитровая» развёртка: все грани большого кубика — в одном пикселе
        List<Face> faces = new ArrayList<>();
        int[][] one = new int[6][];
        for (int i = 0; i < 6; i++) one[i] = new int[] {3, 3, 1, 1};
        box(faces, 0, new double[] {0, 0, 0, 8, 8, 8}, one);
        Plan p = FinishBake.plan(W, H, 1, new boolean[1], faces);
        assertEquals(Mode.TINT, p.modes[0]);
        assertFalse(p.owned(3 * W + 3), "пиксель остаётся серой основой под вершинный цвет");
        int[] out = bake(p, GunFinish.WOODLAND, 0, 0);
        int px = out[3 * W + 3];
        assertEquals((px >> 16) & 0xFF, px & 0xFF, "серый");
    }

    @Test
    void skipCubesNeverTakePart() {
        List<Face> faces = new ArrayList<>();
        box(faces, 0, new double[] {0, 0, 0, 8, 8, 8}, strip(0, 0, 8));
        Plan p = FinishBake.plan(W, H, 1, new boolean[] {true}, faces);
        assertEquals(Mode.TINT, p.modes[0]);
        assertEquals(0, p.count(Mode.BAKED));
        assertFalse(p.owned(0));
    }

    @Test
    void sharedTexelsGoToTheBiggerFaceAndTinyCubesFollow() {
        List<Face> faces = new ArrayList<>();
        // два кубика на одной развёртке (зеркальные половины): оба запекаются, узор — по большему
        box(faces, 0, new double[] {0, 0, 0, 8, 8, 8}, strip(0, 0, 8));
        box(faces, 1, new double[] {20, 0, 0, 24, 4, 4}, strip(0, 0, 8));
        // крошка: грани 0,2×0,2 единицы смотрят в пиксели первого кубика, своих текселей нет
        int[][] dot = new int[6][];
        for (int i = 0; i < 6; i++) dot[i] = new int[] {2, 2, 0, 0};
        box(faces, 2, new double[] {30, 0, 0, 30.2, 0.2, 0.2}, dot);
        Plan p = FinishBake.plan(W, H, 3, new boolean[3], faces);
        assertEquals(Mode.BAKED, p.modes[0]);
        assertEquals(Mode.BAKED, p.modes[1]);
        assertEquals(Mode.FOLLOW, p.modes[2], "показывает запечённые пиксели соседа — вершинный цвет не нужен");
        int[] both = bake(p, GunFinish.SUNSET, 0, 0);
        List<Face> alone = new ArrayList<>();
        box(alone, 0, new double[] {0, 0, 0, 8, 8, 8}, strip(0, 0, 8));
        int[] big = bake(FinishBake.plan(W, H, 1, new boolean[1], alone), GunFinish.SUNSET, 0, 0);
        for (int k = 0; k < 8 * W; k++) assertEquals(big[k], both[k], "узор общих пикселей — от большего кубика");
    }

    @Test
    void sparseCubeBakesItsOwnFreeTexels() {
        // фаска: маленький кубик, на грань — один пиксель; половина его пикселей занята плотным соседом.
        // Раньше свободные оставались серой основой без цвета — в игре фаски были светло-серыми.
        List<Face> faces = new ArrayList<>();
        box(faces, 0, new double[] {0, 0, 0, 8, 8, 8}, strip(0, 0, 8));
        int[][] px = new int[6][];
        for (int i = 0; i < 6; i++) px[i] = new int[] {i < 3 ? 2 + i : 40 + i, i < 3 ? 2 : 40, 1, 1};
        box(faces, 1, new double[] {20, 0, 0, 22, 2, 2}, px);
        Plan p = FinishBake.plan(W, H, 2, new boolean[2], faces);
        assertEquals(Mode.FOLLOW, p.modes[1]);
        for (int i = 3; i < 6; i++) {
            int k = 40 * W + 40 + i;
            assertTrue(p.owned(k), "свободный тексель фаски запекается");
            assertEquals(1, p.faces[p.owner[k]].cube);
        }
        assertEquals(0, p.faces[p.owner[2 * W + 2]].cube, "занятый плотным кубиком — остаётся его");
        int[] out = bake(p, GunFinish.COBALT, 0, 0);
        int c = out[40 * W + 43];
        assertTrue((c & 0xFF) > ((c >> 16) & 0xFF) + 20, "в цвете отделки, не серый");
    }

    @Test
    void onlyOpenEdgesWear() {
        // два кубика вровень встык: кромка стыка закрыта, наружные — открыты
        List<Face> faces = new ArrayList<>();
        box(faces, 0, new double[] {0, 0, 0, 4, 8, 8}, strip(0, 0, 8));
        box(faces, 1, new double[] {0, 0, 8, 4, 8, 16}, strip(0, 16, 8));
        Plan p = FinishBake.plan(W, H, 2, new boolean[2], faces);
        FinishBake.Fm side = p.faces[0]; // −X первого кубика: s идёт по Z от 0 к 8
        assertTrue(side.x0, "наружная кромка (z = 0) открыта");
        assertFalse(side.x1, "кромка стыка с соседом (z = 8) закрыта — полосы сколов по шву не будет");
        assertTrue(side.y0 && side.y1, "верх и низ открыты");
    }

    @Test
    void wearChipsToNativePixelAndGrowsEdgesFirst() {
        // плотность как у настоящих стволов: 2 пикселя на единицу модели; грани — два ряда по три
        int n = 20;
        int[][] rects = new int[6][];
        for (int i = 0; i < 6; i++) rects[i] = new int[] {(i % 3) * n, (i / 3) * n, n, n};
        List<Face> faces = new ArrayList<>();
        box(faces, 0, new double[] {0, 0, 0, 10, 10, 10}, rects);
        Plan p = FinishBake.plan(W, H, 1, new boolean[1], faces);
        int bare = bare(0xFF808080);
        int[] chips = new int[3];
        int edge = 0, middle = 0;
        int[] wears = {0, 500, 999};
        for (int i = 0; i < wears.length; i++) {
            int[] out = bake(p, GunFinish.COBALT, wears[i], 0);
            for (int y = 0; y < 2 * n; y++) {
                for (int x = 0; x < 3 * n; x++) {
                    if (out[y * W + x] != bare) continue;
                    chips[i]++;
                    if (i == 2) {
                        int fx = x % n, fy = y % n;
                        if (fx == 0 || fx == n - 1 || fy == 0 || fy == n - 1) edge++;
                        else if (fx >= 5 && fx < n - 5 && fy >= 5 && fy < n - 5) middle++;
                    }
                }
            }
        }
        assertEquals(0, chips[0], "новая — без сколов");
        assertTrue(chips[2] > 0 && chips[2] > 2 * chips[1], "сколы растут с износом: " + chips[1] + " → " + chips[2]);
        // кромочных пикселей на грани 4n − 4, серединных (n − 10)²
        double edgeShare = edge / (4.0 * n - 4), midShare = middle / (double) ((n - 10) * (n - 10));
        assertTrue(edgeShare > 1.25 * midShare, "кромки стираются первыми: " + edge + " / " + middle);
    }

    @Test
    void patternSeedMovesThePatternAndZeroKeepsIt() {
        List<Face> faces = new ArrayList<>();
        box(faces, 0, new double[] {0, 0, 0, 8, 8, 8}, strip(0, 0, 8));
        Plan p = FinishBake.plan(W, H, 1, new boolean[1], faces);
        int[] a = bake(p, GunFinish.WOODLAND, 0, 0), b = bake(p, GunFinish.WOODLAND, 0, 517);
        int diff = 0;
        for (int k = 0; k < 8 * W; k++) if (a[k] != b[k]) diff++;
        assertTrue(diff > 40, "другой узор экземпляра — пятна в других местах: " + diff);
        assertEquals(0.0, GunFinish.seedShift(0)[2], "узор 0 — без сдвига (старые предметы)");
        assertNotEquals(GunFinish.seedShift(1)[2], GunFinish.seedShift(2)[2]);
    }

    @Test
    void unpaintedPixelsStayNative() {
        List<Face> faces = new ArrayList<>();
        box(faces, 0, new double[] {0, 0, 0, 8, 8, 8}, strip(0, 0, 8));
        Plan p = FinishBake.plan(W, H, 1, new boolean[1], faces);
        int[] src = grey();
        src[2 * W + 2] = 0xFF123456;
        int[] out = FinishBake.bake(p, src, new BitSet(W * H), lum(), new double[] {0, 1}, GunFinish.HORNET, 500, 3);
        assertEquals(0xFF123456, out[2 * W + 2], "металл и дерево обычной отделки — как в паке");
    }

    private static int bare(int argb) {
        int v = Math.min(255, (int) Math.round((argb & 0xFF) * 1.12 + 14));
        return 0xFF000000 | (v << 16) | (v << 8) | v;
    }
}
