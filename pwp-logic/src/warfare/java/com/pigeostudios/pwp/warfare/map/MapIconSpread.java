package com.pigeostudios.pwp.warfare.map;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Разведение слипшихся значков карты (техника в мейне) с наименьшим сдвигом: каждый значок начинает со своей точки,
 * соседи ближе шага {@code size + gap} расталкиваются ровно настолько, чтобы не перекрываться (вдоль линии, их
 * соединяющей), препятствие выталкивает значок по кратчайшей оси. Поэтому раскладка повторяет настоящую: ряд машин
 * остаётся рядом (раздвинутым вдоль себя), верхняя машина — сверху, общий центр стопки не уезжает. Машины в одной точке
 * расходятся плотной «подсолнечной» кучкой вокруг неё.
 *
 * <p>Группа — значки, которые пришлось раздвигать друг от друга. Группа больше {@code collapseAt} — или такая, которую
 * пришлось бы развести дальше {@link #CROWD_SHIFT} шага от настоящих мест, — без курсора рядом сворачивается в один
 * значок с числом: машину, стоящую ближе всех к середине группы (или машину игрока), на её настоящей точке — значок
 * всегда там, где машина есть. Наведение (круг разведённой группы) раскрывает её, приближение карты разводит точки
 * само. Свернуть и развернуть — с запасом ({@link #CROWD_KEEP}): колонна, где расстояния «дышат» на пиксель, не мигает
 * между значком с числом и разведёнными.
 *
 * <p>Препятствия — то, что уже нарисовано и не двигается. Техника на карте их не передаёт: обход значка мейна и своей
 * стрелки уводил машину на десятки блоков от настоящего места (стоишь у машины — на карте она далеко); препятствия —
 * для значков, которым точность места не важнее читаемости. Значок, которого расталкивание не вывело на свободное место (зажат между препятствиями), берёт ближайшее к
 * своей точке свободное место; не нашлось и его — остаётся где есть (лучше наложение, чем пропавшая машина).
 *
 * <p>Координаты — экранные пиксели. Раскладка детерминирована: на том же входе кадр не прыгает.
 */
public final class MapIconSpread {
    private MapIconSpread() {}

    /** Радиус поиска свободного места для зажатого значка — в шагах. */
    public static final int MAX_RINGS = 8;

    /** Проходов расталкивания (значков на карте — десятки, проход — пары значков). */
    private static final int ITERATIONS = 240;

    /** Последние проходы — без притяжения к своей точке: в конце остаются только ограничения. */
    private static final int FINAL_HARD = 40;

    /** Притяжение к своей точке за проход: собирает раскладку плотнее, не давая ей расползаться. */
    private static final double PULL = 0.08;

    /**
     * Кучка сворачивается, если разведение увело бы значок дальше стольких шагов от его места: три-четыре машины в одной
     * точке расходятся (сдвиг 0,58–0,71 шага), пять и больше — сворачиваются (пятиугольник — 0,85 шага).
     */
    static final double CROWD_SHIFT = 0.75;

    /**
     * Свёрнутая в прошлом кадре кучка разворачивается, только когда сдвиг стал меньше стольких шагов: запас больше
     * дрожи едущей колонны и округления камеры, идущей за игроком (±1 px).
     */
    static final double CROWD_KEEP = 0.55;

    /** Золотой угол — направления «подсолнуха» для машин в одной точке. */
    private static final double GOLDEN = Math.PI * (3 - Math.sqrt(5));

    /** Значок {@code index} входа на экране в ({@code x}, {@code y}); {@code moved} — сдвинут от своей точки. */
    public record Placed(int index, int x, int y, boolean moved) {}

    /**
     * Группа раздвинутых значков: центр (среднее настоящих точек), участники (индексы входа; первый — значок свёрнутой
     * группы), радиус разведённой группы (центр → центр самого дальнего значка), тесная ли она ({@code crowded}: без
     * курсора свернулась бы — передай в следующий кадр как {@code wasCrowded}), свёрнута ли (тогда в
     * {@link Result#icons} один значок — первый участник на своей точке) и рисовать ли точку стоянки
     * ({@code centreFree}: машины стоят почти в одной точке, а сама точка не занята препятствием — значки разошлись
     * вокруг неё, точка показывает, где они на самом деле).
     */
    public record Group(
            int cx, int cy, int[] members, int radius, boolean crowded, boolean collapsed, boolean centreFree) {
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
        return layout(xs, ys, size, gap, collapseAt, mx, my, obstacles, bounds, -1);
    }

    /**
     * Раскладка с закреплённым значком {@code pinned} (индекс входа; −1 — нет): он стоит ровно на своей точке, соседи
     * расходятся вокруг него; свёрнутая его группа — его значок на его точке. Это машина игрока — та, в которой он сидит или у которой
     * стоит: рядом с собой игрок сверяет карту с тем, что видит, и там сдвиг значка обманывает сильнее всего.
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
            int[] bounds,
            int pinned) {
        return layout(xs, ys, size, gap, collapseAt, mx, my, obstacles, bounds, pinned, null);
    }

    /**
     * Раскладка с памятью прошлого кадра: {@code wasCrowded[i]} — значок {@code i} был в тесной группе
     * ({@link Group#crowded}); такая группа остаётся свёрнутой, пока сдвиг не меньше {@link #CROWD_KEEP} шага. null —
     * без памяти.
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
            int[] bounds,
            int pinned,
            boolean[] wasCrowded) {
        int n = Math.min(xs.length, ys.length);
        int pin = pinned >= 0 && pinned < n ? pinned : -1;
        int step = Math.max(1, size + gap);
        Ctx ctx = new Ctx(size, gap, step, obstacles == null ? List.of() : obstacles, bounds);

        // раскрытая раскладка всех значков — по ней видны группы и их радиус (наведение)
        double[] tx = new double[n], ty = new double[n];
        for (int i = 0; i < n; i++) {
            tx[i] = xs[i];
            ty[i] = ys[i];
        }
        int[][] open = ctx.spread(tx, ty, pin);
        List<int[]> groups = groups(xs, ys, open, step);

        List<Group> out = new ArrayList<>();
        // какие значки остаются на экране: свёрнутая группа — один значок (первый участник) на его настоящей точке
        int[] slot = new int[n];
        Arrays.fill(slot, -1);
        List<Integer> keep = new ArrayList<>();
        List<double[]> pts = new ArrayList<>();
        boolean anyCollapsed = false;
        boolean[] done = new boolean[n];
        for (int[] g : groups) {
            double[] c = centre(g, xs, ys);
            int cx = (int) Math.round(c[0]), cy = (int) Math.round(c[1]);
            int radius = 0;
            double shift = 0;
            boolean tight = true, was = false;
            int face = g[0];
            double faceD = Double.MAX_VALUE;
            for (int i : g) {
                radius = Math.max(radius, (int) Math.ceil(Math.hypot(open[i][0] - c[0], open[i][1] - c[1])));
                shift = Math.max(shift, Math.hypot(open[i][0] - xs[i], open[i][1] - ys[i]));
                double d = Math.hypot(xs[i] - c[0], ys[i] - c[1]);
                if (d > step / 2.0) tight = false;
                // значок свёрнутой группы — машина ближе всех к середине (середина длинной группы бывает пустой)
                if (d < faceD - 1e-9) {
                    faceD = d;
                    face = i;
                }
                if (wasCrowded != null && i < wasCrowded.length && wasCrowded[i]) was = true;
            }
            // машина игрока — значок группы всегда она
            if (pin >= 0) for (int i : g) if (i == pin) face = pin;
            for (int k = 1; k < g.length; k++) {
                if (g[k] != face) continue;
                System.arraycopy(g, 0, g, 1, k);
                g[0] = face;
                break;
            }
            // сворачивается большая стопка и кучка, которую пришлось бы развести далеко от настоящих мест:
            // на мелком зуме пять машин мейна в 5 px друг от друга разошлись бы на ~25 px (десятки метров), а
            // сосед закреплённой машины отошёл бы на весь шаг — честнее один значок с числом, наведение раскроет.
            // Свёрнутая в прошлом кадре держится до меньшего сдвига: на пороге колонна мигала бы
            double limit = (was ? CROWD_KEEP : CROWD_SHIFT) * step;
            boolean crowded = collapseAt > 1 && (g.length > collapseAt || shift > limit);
            boolean collapsed = crowded && !near(cx, cy, radius, mx, my, step);
            out.add(new Group(cx, cy, g, radius, crowded, collapsed, tight && ctx.freeOfObstacles(cx, cy)));
            if (!collapsed) continue;
            anyCollapsed = true;
            slot[g[0]] = keep.size();
            keep.add(g[0]);
            pts.add(new double[] {xs[g[0]], ys[g[0]]});
            for (int i : g) done[i] = true;
        }
        if (!anyCollapsed) {
            List<Placed> icons = new ArrayList<>(n);
            for (int i = 0; i < n; i++) icons.add(placed(i, open[i], xs, ys));
            return new Result(icons, out);
        }
        // свёрнутые группы стали одним значком — остальным больше не нужно от них отодвигаться
        for (int i = 0; i < n; i++) {
            if (done[i]) continue;
            slot[i] = keep.size();
            keep.add(i);
            pts.add(new double[] {xs[i], ys[i]});
        }
        double[] kx = new double[keep.size()], ky = new double[keep.size()];
        for (int k = 0; k < kx.length; k++) {
            kx[k] = pts.get(k)[0];
            ky[k] = pts.get(k)[1];
        }
        int[][] shut = ctx.spread(kx, ky, pin >= 0 ? slot[pin] : -1);
        List<Placed> icons = new ArrayList<>(keep.size());
        for (int i = 0; i < n; i++) if (slot[i] >= 0) icons.add(placed(i, shut[slot[i]], xs, ys));
        return new Result(icons, out);
    }

    private static Placed placed(int i, int[] p, int[] xs, int[] ys) {
        return new Placed(i, p[0], p[1], p[0] != xs[i] || p[1] != ys[i]);
    }

    /** Состояние раскладки кадра: препятствия и границы. */
    private static final class Ctx {
        final int half, pad, step;
        final List<int[]> obs;
        final int[] bounds;

        Ctx(int size, int gap, int step, List<int[]> obs, int[] bounds) {
            this.half = size / 2;
            this.pad = (gap + 1) / 2;
            this.step = step;
            this.obs = obs;
            this.bounds = bounds;
        }

        boolean freeOfObstacles(double x, double y) {
            double x0 = x - half - pad, y0 = y - half - pad, x1 = x + half + pad, y1 = y + half + pad;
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

        /**
         * Наименьшее расталкивание точек ({@code tx}, {@code ty}): пары ближе шага расходятся поровну вдоль линии между
         * ними, препятствие выталкивает по кратчайшей оси, граница карты держит отодвинутый значок внутри. Значок,
         * оставшийся на препятствии или на соседе, — на ближайшее свободное место у своей точки. Значок {@code pin}
         * (−1 — нет) не двигается: соседи отходят от него на весь шаг.
         */
        int[][] spread(double[] tx, double[] ty, int pin) {
            int n = tx.length;
            double[] x = tx.clone(), y = ty.clone();
            // совпавшие точки разводятся «подсолнухом»: k-я — под золотым углом на k-м витке (сдвиг в тысячные px —
            // только направление, расстояние набирает расталкивание)
            for (int i = 0; i < n; i++) {
                if (i == pin) continue;
                for (int j = 0; j < i; j++) {
                    if (Math.abs(tx[i] - tx[j]) < 1e-6 && Math.abs(ty[i] - ty[j]) < 1e-6) {
                        double r = 1e-3 * Math.sqrt(i + 0.5), a = -Math.PI / 2 + GOLDEN * i;
                        x[i] += r * Math.cos(a);
                        y[i] += r * Math.sin(a);
                        break;
                    }
                }
            }
            // с запасом на округление до пикселя
            double min = step + 0.1;
            boolean any = false;
            for (int i = 0; i < n && !any; i++) {
                if (!freeOfObstacles(x[i], y[i])) any = true;
                for (int j = i + 1; j < n && !any; j++) if (Math.hypot(x[i] - x[j], y[i] - y[j]) < min) any = true;
            }
            if (any) {
                double[] ddx = new double[n], ddy = new double[n];
                for (int it = 0; it < ITERATIONS; it++) {
                    if (it < ITERATIONS - FINAL_HARD) {
                        for (int i = 0; i < n; i++) {
                            x[i] += (tx[i] - x[i]) * PULL;
                            y[i] += (ty[i] - y[i]) * PULL;
                        }
                    }
                    // мягкая фаза — сдвиги прохода от одного состояния с половинным шагом (средний значок ряда не
                    // проскакивает соседей); жёсткая — по парам сразу: порядок уже сложился, остаются доли пикселя
                    boolean soft = it < ITERATIONS - FINAL_HARD;
                    Arrays.fill(ddx, 0);
                    Arrays.fill(ddy, 0);
                    boolean moved = false;
                    for (int i = 0; i < n; i++) {
                        for (int j = i + 1; j < n; j++) {
                            double dx = x[j] - x[i], dy = y[j] - y[i];
                            double d = Math.hypot(dx, dy);
                            if (d >= min) continue;
                            double overlap = min - d;
                            if (d < 1e-9) {
                                double a = -Math.PI / 2 + GOLDEN * j;
                                dx = Math.cos(a);
                                dy = Math.sin(a);
                                d = 1;
                            }
                            // закреплённый не двигается — второй отходит на всё перекрытие
                            double pi = j == pin ? overlap / d : i == pin ? 0 : overlap / 2 / d;
                            double pj = i == pin ? overlap / d : j == pin ? 0 : overlap / 2 / d;
                            moved = true;
                            if (soft) {
                                ddx[i] -= dx * pi;
                                ddy[i] -= dy * pi;
                                ddx[j] += dx * pj;
                                ddy[j] += dy * pj;
                            } else {
                                x[i] -= dx * pi;
                                y[i] -= dy * pi;
                                x[j] += dx * pj;
                                y[j] += dy * pj;
                            }
                        }
                    }
                    if (soft) {
                        for (int i = 0; i < n; i++) {
                            x[i] += ddx[i] * 0.5;
                            y[i] += ddy[i] * 0.5;
                        }
                    }
                    for (int i = 0; i < n; i++) {
                        if (i == pin) continue;
                        moved |= pushOut(x, y, tx, ty, i);
                        clamp(x, y, tx, ty, i);
                    }
                    if (!moved && it >= ITERATIONS - FINAL_HARD) break;
                }
            }
            int[][] got = new int[n][];
            for (int i = 0; i < n; i++) got[i] = new int[] {(int) Math.round(x[i]), (int) Math.round(y[i])};
            // зажатые (между препятствиями, в углу карты) — на ближайшее к своей точке свободное место
            for (int i = 0; i < n; i++) {
                if (i == pin || fits(got, i, got[i][0], got[i][1])) continue;
                int[] spot = nearestFree(got, i, tx[i], ty[i]);
                if (spot != null) got[i] = spot;
            }
            return got;
        }

        /**
         * Вытолкнуть значок {@code i} из препятствий; true — сдвинут. Сторона — кратчайший выход своей точки, если она
         * сама на препятствии (вся стопка на подписи мейна уходит в одну сторону, а не врассыпную), иначе — кратчайший
         * выход значка оттуда, где он сейчас.
         */
        private boolean pushOut(double[] x, double[] y, double[] tx, double[] ty, int i) {
            boolean moved = false;
            int e = half + pad;
            for (int[] o : obs) {
                double left = x[i] + e - o[0], right = o[2] - (x[i] - e);
                double up = y[i] + e - o[1], down = o[3] - (y[i] - e);
                if (left <= 0 || right <= 0 || up <= 0 || down <= 0) continue;
                int side = exitSide(left, right, up, down);
                double tl = tx[i] + e - o[0], tr = o[2] - (tx[i] - e);
                double tu = ty[i] + e - o[1], td = o[3] - (ty[i] - e);
                if (tl > 0 && tr > 0 && tu > 0 && td > 0) side = exitSide(tl, tr, tu, td);
                // +0,01 — чтобы край в край не считался касанием на следующем проходе
                switch (side) {
                    case 0 -> x[i] -= left + 0.01;
                    case 1 -> x[i] += right + 0.01;
                    case 2 -> y[i] -= up + 0.01;
                    default -> y[i] += down + 0.01;
                }
                moved = true;
            }
            return moved;
        }

        /** Кратчайший выход: 0 — влево, 1 — вправо, 2 — вверх, 3 — вниз. */
        private static int exitSide(double left, double right, double up, double down) {
            double m = Math.min(Math.min(left, right), Math.min(up, down));
            if (m == left) return 0;
            if (m == right) return 1;
            return m == up ? 2 : 3;
        }

        /** Значок внутри карты; если своя точка у самого края — не дальше неё (свою точку не отнимаем). */
        private void clamp(double[] x, double[] y, double[] tx, double[] ty, int i) {
            if (bounds == null) return;
            x[i] = Math.max(Math.min(bounds[0] + half, tx[i]), Math.min(Math.max(bounds[2] - half, tx[i]), x[i]));
            y[i] = Math.max(Math.min(bounds[1] + half, ty[i]), Math.min(Math.max(bounds[3] - half, ty[i]), y[i]));
        }

        /** Значок {@code i} в ({@code px}, {@code py}) не на препятствии и не ближе шага к остальным. */
        private boolean fits(int[][] got, int i, int px, int py) {
            if (!freeOfObstacles(px, py)) return false;
            // округление до пикселя — допуск 1,5 px
            double min = step - 1.5;
            for (int j = 0; j < got.length; j++) {
                if (j != i && Math.hypot(got[j][0] - px, got[j][1] - py) < min) return false;
            }
            return true;
        }

        /** Ближайшее к своей точке свободное место (кольца через полшага, обход сверху); null — нет в радиусе. */
        private int[] nearestFree(int[][] got, int i, double ox, double oy) {
            int[] best = null;
            double bestD = Double.MAX_VALUE;
            double dr = step / 2.0;
            for (int ring = 0; ring <= 2 * MAX_RINGS; ring++) {
                double r = ring * dr;
                // кольцо дальше лучшего найденного ничего ближе не даст
                if (r - 0.75 > bestD) break;
                int cap = ring == 0 ? 1 : Math.max(8, capacity(r, dr));
                for (int k = 0; k < cap; k++) {
                    double a = -Math.PI / 2 + 2 * Math.PI * k / cap;
                    int px = (int) Math.round(ox + r * Math.cos(a)), py = (int) Math.round(oy + r * Math.sin(a));
                    double d = Math.hypot(px - ox, py - oy);
                    if (d >= bestD || !inBounds(px, py) || !fits(got, i, px, py)) continue;
                    best = new int[] {px, py};
                    bestD = d;
                }
            }
            return best;
        }
    }

    private static boolean near(int cx, int cy, int radius, int mx, int my, int step) {
        long dx = mx - cx, dy = my - cy;
        long r = radius + step / 2 + 1;
        return dx * dx + dy * dy <= r * r;
    }

    /** Вместимость кольца радиуса {@code r}: столько точек, сколько встанет с хордой не меньше {@code step}. */
    static int capacity(double r, double step) {
        if (r <= 0) return 1;
        double s = Math.min(1.0, step / (2 * r));
        return Math.max(1, (int) Math.floor(Math.PI / Math.asin(s) + 1e-9));
    }

    /**
     * Группы: значки, раздвинутые друг от друга, — настоящие точки ближе шага или сдвинутый значок встал вплотную к
     * соседу. Только группы из двух и больше; участники — по порядку входа, группы — по первому участнику.
     */
    private static List<int[]> groups(int[] xs, int[] ys, int[][] at, int step) {
        int n = at.length;
        int[] parent = new int[n];
        for (int i = 0; i < n; i++) parent[i] = i;
        for (int i = 0; i < n; i++) {
            boolean mi = at[i][0] != xs[i] || at[i][1] != ys[i];
            for (int j = i + 1; j < n; j++) {
                boolean mj = at[j][0] != xs[j] || at[j][1] != ys[j];
                boolean stacked = dist2(xs[i], ys[i], xs[j], ys[j]) < (long) step * step;
                boolean touching = (mi || mj) && Math.hypot(at[i][0] - at[j][0], at[i][1] - at[j][1]) < step + 1.5;
                if (stacked || touching) union(parent, i, j);
            }
        }
        List<int[]> out = new ArrayList<>();
        int[] count = new int[n];
        for (int i = 0; i < n; i++) count[find(parent, i)]++;
        int[][] byRoot = new int[n][];
        int[] fill = new int[n];
        for (int i = 0; i < n; i++) {
            int r = find(parent, i);
            if (count[r] < 2) continue;
            if (byRoot[r] == null) {
                byRoot[r] = new int[count[r]];
                out.add(byRoot[r]);
            }
            byRoot[r][fill[r]++] = i;
        }
        return out;
    }

    private static double[] centre(int[] g, int[] xs, int[] ys) {
        double sx = 0, sy = 0;
        for (int i : g) {
            sx += xs[i];
            sy += ys[i];
        }
        return new double[] {sx / g.length, sy / g.length};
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
