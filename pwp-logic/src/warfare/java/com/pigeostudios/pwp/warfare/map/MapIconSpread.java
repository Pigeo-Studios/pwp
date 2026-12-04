package com.pigeostudios.pwp.warfare.map;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Разведение слипшихся значков карты (техника в мейне): значки ближе шага {@code size + gap} собираются в группу и
 * встают кольцами вокруг её центра (первое кольцо — по хорде в шаг, дальше — кольца через шаг). Группа больше
 * {@code collapseAt} без курсора рядом сворачивается в один значок с числом; наведение (круг разведённой группы)
 * раскрывает её, приближение карты разводит точки само.
 *
 * <p>Препятствия — то, что уже нарисовано и не двигается (значок и подпись мейна, своя стрелка, плашки карты, подписи):
 * значок на препятствие не встаёт, а берёт следующее свободное место колец вокруг своей группы. Одиночный значок,
 * лежащий на препятствии, тоже отодвигается. Не нашлось места в {@link #MAX_RINGS} кольцах — значок остаётся на своём
 * месте раскладки (лучше наложение, чем пропавшая машина).
 *
 * <p>Координаты — экранные пиксели. Порядок значков в группе — порядок входа: на одном и том же списке машин раскладка
 * не прыгает от кадра к кадру.
 */
public final class MapIconSpread {
    private MapIconSpread() {}

    /** Сколько колец вокруг группы перебирать в поисках свободного места. */
    public static final int MAX_RINGS = 8;

    /** Значок {@code index} входа на экране в ({@code x}, {@code y}); {@code moved} — сдвинут от своей точки. */
    public record Placed(int index, int x, int y, boolean moved) {}

    /**
     * Группа слипшихся значков: центр, участники (индексы входа), радиус разведённой группы (центр → центр самого
     * дальнего значка), свёрнута ли она (тогда в {@link Result#icons} один значок — первый участник) и свободен ли
     * центр от препятствий (рисовать ли точку стоянки).
     */
    public record Group(int cx, int cy, int[] members, int radius, boolean collapsed, boolean centreFree) {
        /** Курсор раскрывает группу, пока он в круге разведённой группы (с полшага запаса). */
        public boolean hovered(int mx, int my, int step) {
            return near(cx, cy, radius, mx, my, step);
        }
    }

    public record Result(List<Placed> icons, List<Group> groups) {}

    /** Раскладка без препятствий и границ. */
    public static Result layout(int[] xs, int[] ys, int size, int gap, int collapseAt, int mx, int my) {
        return layout(xs, ys, size, gap, collapseAt, mx, my, List.of(), null);
    }

    /**
     * Раскладка значков.
     *
     * @param xs, ys экранные точки значков
     * @param size сторона значка
     * @param gap зазор между соседними значками (и до препятствия)
     * @param collapseAt группа больше этого числа сворачивается (≤ 1 — не сворачивать никогда)
     * @param mx, my курсор (раскрывает свёрнутую группу); вне карты — любое далёкое значение
     * @param obstacles занятые прямоугольники {@code {x0, y0, x1, y1}} (правая и нижняя граница не входят)
     * @param bounds область карты {@code {x0, y0, x1, y1}}: отодвинутый значок не выходит за неё; null — без границ
     */
    public static Result layout(
            int[] xs,
            int[] ys,
            int size,
            int gap,
            int collapseAt,
            int mx,
            int my,
            List<int[]> obstacles,
            int[] bounds) {
        int n = Math.min(xs.length, ys.length);
        int step = Math.max(1, size + gap);
        List<int[]> obs = obstacles == null ? List.of() : obstacles;
        int[] parent = new int[n];
        for (int i = 0; i < n; i++) parent[i] = i;
        // слипшиеся точки
        for (int i = 0; i < n; i++) {
            for (int j = i + 1; j < n; j++) {
                if (dist2(xs[i], ys[i], xs[j], ys[j]) < (long) step * step) union(parent, i, j);
            }
        }
        // разведённые группы, задевшие соседа, сливаются; каждый проход хотя бы одно слияние или выход
        for (int pass = 0; pass < n; pass++) {
            List<int[]> gs = groups(parent, n);
            boolean merged = false;
            for (int a = 0; a < gs.size() && !merged; a++) {
                double[] ca = centre(gs.get(a), xs, ys);
                double ra = spreadRadius(gs.get(a).length, step) + step / 2.0;
                for (int b = a + 1; b < gs.size(); b++) {
                    double[] cb = centre(gs.get(b), xs, ys);
                    double rb = spreadRadius(gs.get(b).length, step) + step / 2.0;
                    double dx = ca[0] - cb[0], dy = ca[1] - cb[1];
                    // +1 px — запас на округление слотов до пикселя
                    if (Math.sqrt(dx * dx + dy * dy) < ra + rb + 1.0
                            && (gs.get(a).length > 1 || gs.get(b).length > 1)) {
                        union(parent, gs.get(a)[0], gs.get(b)[0]);
                        merged = true;
                        break;
                    }
                }
            }
            if (!merged) break;
        }

        // одиночки ставятся первыми (они на своих местах и не двигаются без нужды), затем группы — крупные раньше
        List<int[]> order = groups(parent, n);
        order.sort((p, q) -> {
            if ((p.length == 1) != (q.length == 1)) return p.length == 1 ? -1 : 1;
            if (p.length != q.length) return Integer.compare(q.length, p.length);
            return Integer.compare(p[0], q[0]);
        });
        Ctx ctx = new Ctx(size, gap, step, obs, bounds);
        List<Placed> icons = new ArrayList<>(n);
        List<Group> out = new ArrayList<>();
        for (int[] g : order) {
            double[] c = centre(g, xs, ys);
            int cx = (int) Math.round(c[0]), cy = (int) Math.round(c[1]);
            if (g.length == 1) {
                int[] p = ctx.place(new double[][] {{xs[g[0]], ys[g[0]]}}, c, 1, true)[0];
                ctx.commit(p);
                icons.add(new Placed(g[0], p[0], p[1], p[0] != xs[g[0]] || p[1] != ys[g[0]]));
                continue;
            }
            // раскрытая раскладка — пробно: по её радиусу решается, раскрывает ли курсор группу
            double[][] pref = slots(g.length, step);
            double[][] prefAbs = new double[g.length][];
            for (int k = 0; k < g.length; k++) prefAbs[k] = new double[] {c[0] + pref[k][0], c[1] + pref[k][1]};
            int[][] open = ctx.place(prefAbs, c, g.length, false);
            int radius = 0;
            for (int[] p : open) radius = Math.max(radius, (int) Math.ceil(Math.hypot(p[0] - c[0], p[1] - c[1])));
            boolean collapsed = collapseAt > 1 && g.length > collapseAt && !near(cx, cy, radius, mx, my, step);
            boolean centreFree = ctx.freeOfObstacles(cx, cy);
            out.add(new Group(cx, cy, g, radius, collapsed, centreFree));
            if (collapsed) {
                int[] p = ctx.place(new double[][] {{cx, cy}}, c, 1, true)[0];
                ctx.commit(p);
                icons.add(new Placed(g[0], p[0], p[1], p[0] != xs[g[0]] || p[1] != ys[g[0]]));
                continue;
            }
            for (int k = 0; k < g.length; k++) {
                ctx.commit(open[k]);
                icons.add(new Placed(g[k], open[k][0], open[k][1], open[k][0] != xs[g[k]] || open[k][1] != ys[g[k]]));
            }
        }
        icons.sort((p, q) -> Integer.compare(p.index(), q.index()));
        return new Result(icons, out);
    }

    /** Состояние раскладки кадра: препятствия, границы и уже поставленные значки. */
    private static final class Ctx {
        final int half, pad, step;
        final List<int[]> obs;
        final int[] bounds;
        final List<int[]> placed = new ArrayList<>();

        Ctx(int size, int gap, int step, List<int[]> obs, int[] bounds) {
            this.half = size / 2;
            this.pad = (gap + 1) / 2;
            this.step = step;
            this.obs = obs;
            this.bounds = bounds;
        }

        void commit(int[] p) {
            placed.add(p);
        }

        boolean freeOfObstacles(int x, int y) {
            int x0 = x - half - pad, y0 = y - half - pad, x1 = x + half + pad, y1 = y + half + pad;
            for (int[] o : obs) if (x0 < o[2] && x1 > o[0] && y0 < o[3] && y1 > o[1]) return false;
            return true;
        }

        boolean inBounds(int x, int y) {
            return bounds == null
                    || (x - half >= bounds[0]
                            && y - half >= bounds[1]
                            && x + half <= bounds[2]
                            && y + half <= bounds[3]);
        }

        boolean free(int x, int y, List<int[]> extra) {
            if (!freeOfObstacles(x, y)) return false;
            // округление слотов до пикселя — допуск 1,5 px
            double min = step - 1.5;
            for (int[] p : placed) if (Math.hypot(p[0] - x, p[1] - y) < min) return false;
            for (int[] p : extra) if (Math.hypot(p[0] - x, p[1] - y) < min) return false;
            return true;
        }

        /**
         * Места для {@code count} значков: сначала предпочтённые {@code pref} (все свободны — берутся они), иначе —
         * свободные места колец вокруг {@code c} ({@code withCentre} — сам центр первым кандидатом); не хватило —
         * остаток на предпочтённых местах.
         */
        int[][] place(double[][] pref, double[] c, int count, boolean withCentre) {
            int[][] want = new int[count][];
            for (int k = 0; k < count; k++)
                want[k] = new int[] {(int) Math.round(pref[k][0]), (int) Math.round(pref[k][1])};
            List<int[]> taken = new ArrayList<>();
            boolean ok = true;
            for (int[] p : want) {
                if (!free(p[0], p[1], taken) || !placedInBoundsOrOwn(p, c)) {
                    ok = false;
                    break;
                }
                taken.add(p);
            }
            if (ok) return want;
            taken.clear();
            int[][] got = new int[count][];
            int filled = 0;
            if (withCentre) {
                int x = (int) Math.round(c[0]), y = (int) Math.round(c[1]);
                if (free(x, y, taken) && inBounds(x, y)) {
                    got[filled++] = new int[] {x, y};
                    taken.add(got[filled - 1]);
                }
            }
            for (int ring = 1; ring <= MAX_RINGS && filled < count; ring++) {
                double r = ring * (double) step;
                int cap = capacity(r, step);
                for (int k = 0; k < cap && filled < count; k++) {
                    double a = -Math.PI / 2 + 2 * Math.PI * k / cap;
                    int x = (int) Math.round(c[0] + r * Math.cos(a)), y = (int) Math.round(c[1] + r * Math.sin(a));
                    if (!inBounds(x, y) || !free(x, y, taken)) continue;
                    got[filled++] = new int[] {x, y};
                    taken.add(got[filled - 1]);
                }
            }
            for (int k = filled; k < count; k++) got[k] = want[k];
            return got;
        }

        /** Предпочтённое место вне границ допустимо только если это исходная точка (центр одиночки). */
        private boolean placedInBoundsOrOwn(int[] p, double[] c) {
            return inBounds(p[0], p[1]) || (p[0] == (int) Math.round(c[0]) && p[1] == (int) Math.round(c[1]));
        }
    }

    private static boolean near(int cx, int cy, int radius, int mx, int my, int step) {
        long dx = mx - cx, dy = my - cy;
        long r = radius + step / 2 + 1;
        return dx * dx + dy * dy <= r * r;
    }

    /** Радиус первого кольца на {@code m} значков: хорда между соседями — шаг (два значка — по полшага от центра). */
    static double firstRing(int m, double step) {
        if (m <= 1) return 0;
        return step / (2 * Math.sin(Math.PI / m));
    }

    /** Вместимость кольца радиуса {@code r}: столько значков, сколько встанет с хордой не меньше шага. */
    static int capacity(double r, double step) {
        if (r <= 0) return 1;
        double s = Math.min(1.0, step / (2 * r));
        return Math.max(1, (int) Math.floor(Math.PI / Math.asin(s) + 1e-9));
    }

    /** Смещения слотов группы от центра: первое кольцо до 6 значков, дальше кольца через шаг; старт — сверху. */
    static double[][] slots(int n, double step) {
        double[][] out = new double[n][];
        int placed = 0;
        int firstCap = Math.min(n, 6);
        double r = firstRing(firstCap, step);
        int cap = firstCap;
        while (placed < n) {
            int m = Math.min(cap, n - placed);
            // неполное внешнее кольцо — значки поровну по кругу
            for (int k = 0; k < m; k++) {
                double a = -Math.PI / 2 + 2 * Math.PI * k / m;
                out[placed + k] = new double[] {r * Math.cos(a), r * Math.sin(a)};
            }
            placed += m;
            r += step;
            cap = capacity(r, step);
        }
        return out;
    }

    /** Радиус разведённой группы из {@code n} значков (центр → центр крайнего). */
    static double spreadRadius(int n, double step) {
        if (n <= 1) return 0;
        double[][] s = slots(n, step);
        double r = 0;
        for (double[] p : s) r = Math.max(r, Math.hypot(p[0], p[1]));
        return r;
    }

    private static double[] centre(int[] g, int[] xs, int[] ys) {
        double sx = 0, sy = 0;
        for (int i : g) {
            sx += xs[i];
            sy += ys[i];
        }
        return new double[] {sx / g.length, sy / g.length};
    }

    private static List<int[]> groups(int[] parent, int n) {
        List<int[]> out = new ArrayList<>();
        int[] root = new int[n];
        int[] count = new int[n];
        for (int i = 0; i < n; i++) {
            root[i] = find(parent, i);
            count[root[i]]++;
        }
        int[][] byRoot = new int[n][];
        int[] fill = new int[n];
        for (int i = 0; i < n; i++) {
            int r = root[i];
            if (byRoot[r] == null) {
                byRoot[r] = new int[count[r]];
                out.add(byRoot[r]);
            }
            byRoot[r][fill[r]++] = i;
        }
        for (int[] g : out) Arrays.sort(g);
        return out;
    }

    private static int find(int[] p, int i) {
        while (p[i] != i) {
            p[i] = p[p[i]];
            i = p[i];
        }
        return i;
    }

    private static void union(int[] p, int a, int b) {
        int ra = find(p, a), rb = find(p, b);
        if (ra != rb) p[Math.max(ra, rb)] = Math.min(ra, rb);
    }

    private static long dist2(int x0, int y0, int x1, int y1) {
        long dx = x0 - x1, dy = y0 - y1;
        return dx * dx + dy * dy;
    }
}
