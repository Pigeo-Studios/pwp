package com.pigeostudios.pwp.warfare.map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

class MapIconSpreadTest {
    private static final int SIZE = 14, GAP = 2, STEP = SIZE + GAP;
    private static final int FAR = -100_000;

    @Test
    void isolatedIconsStayInPlace() {
        int[] xs = {10, 60, 200}, ys = {10, 10, 90};
        var r = MapIconSpread.layout(xs, ys, SIZE, GAP, 8, FAR, FAR);
        assertEquals(3, r.icons().size());
        assertTrue(r.groups().isEmpty());
        for (var p : r.icons()) {
            assertEquals(xs[p.index()], p.x());
            assertEquals(ys[p.index()], p.y());
            assertFalse(p.moved());
        }
    }

    @Test
    void stackOfTwoSplitsAroundPoint() {
        var r = MapIconSpread.layout(new int[] {100, 100}, new int[] {50, 50}, SIZE, GAP, 8, FAR, FAR);
        assertEquals(1, r.groups().size());
        assertSpaced(r);
        var g = r.groups().get(0);
        assertEquals(100, g.cx());
        assertEquals(50, g.cy());
    }

    @Test
    void mainBaseStackOfNineDoesNotOverlap() {
        int[] xs = new int[9], ys = new int[9];
        for (int i = 0; i < 9; i++) {
            xs[i] = 300 + (i % 3);
            ys[i] = 200 + (i / 3);
        }
        var r = MapIconSpread.layout(xs, ys, SIZE, GAP, 0, FAR, FAR);
        assertEquals(9, r.icons().size());
        assertSpaced(r);
        // середина сетки 3×3 по симметрии может остаться на своей точке — остальные расходятся от неё
        assertTrue(r.icons().stream().filter(p -> !p.moved()).count() <= 1);
    }

    @Test
    void bigStackCollapsesUntilHovered() {
        int[] xs = new int[10], ys = new int[10];
        for (int i = 0; i < 10; i++) {
            xs[i] = 400;
            ys[i] = 300;
        }
        var shut = MapIconSpread.layout(xs, ys, SIZE, GAP, 8, FAR, FAR);
        assertEquals(1, shut.groups().size());
        assertTrue(shut.groups().get(0).collapsed());
        assertEquals(1, shut.icons().size(), "свёрнутая группа — один значок");
        assertEquals(10, shut.groups().get(0).members().length);

        var open = MapIconSpread.layout(xs, ys, SIZE, GAP, 8, 400, 300);
        assertFalse(open.groups().get(0).collapsed());
        assertEquals(10, open.icons().size());
        assertSpaced(open);
        // курсор на крайнем значке разведённой группы держит её раскрытой
        var edge = open.icons().get(open.icons().size() - 1);
        var still = MapIconSpread.layout(xs, ys, SIZE, GAP, 8, edge.x(), edge.y());
        assertFalse(still.groups().get(0).collapsed());
    }

    @Test
    void spreadGroupSwallowsNeighbourInsteadOfCoveringIt() {
        // стопка из пяти и одиночный значок в полутора шагах: разведённая стопка легла бы на него
        int[] xs = {500, 500, 500, 500, 500, 500 + STEP * 3 / 2};
        int[] ys = {500, 500, 500, 500, 500, 500};
        var r = MapIconSpread.layout(xs, ys, SIZE, GAP, 0, FAR, FAR);
        assertEquals(1, r.groups().size());
        assertEquals(6, r.groups().get(0).members().length);
        assertSpaced(r);
    }

    @Test
    void stableBetweenFrames() {
        int[] xs = {10, 11, 12, 13}, ys = {5, 5, 6, 6};
        var a = MapIconSpread.layout(xs, ys, SIZE, GAP, 8, FAR, FAR);
        var b = MapIconSpread.layout(xs, ys, SIZE, GAP, 8, FAR, FAR);
        assertEquals(a.icons(), b.icons());
    }

    @Test
    void randomFieldsNeverOverlap() {
        Random rnd = new Random(42);
        for (int t = 0; t < 300; t++) {
            int n = 1 + rnd.nextInt(30);
            int[] xs = new int[n], ys = new int[n];
            int spread = 10 + rnd.nextInt(200);
            for (int i = 0; i < n; i++) {
                xs[i] = 500 + rnd.nextInt(spread);
                ys[i] = 500 + rnd.nextInt(spread);
            }
            var r = MapIconSpread.layout(xs, ys, SIZE, GAP, 0, FAR, FAR);
            assertEquals(n, r.icons().size());
            assertSpaced(r);
        }
    }

    @Test
    void ringCapacityKeepsChord() {
        for (double r = STEP / 2.0; r <= STEP * 8; r += 1.5) {
            int cap = MapIconSpread.capacity(r, STEP);
            double chord = 2 * r * Math.sin(Math.PI / cap);
            assertTrue(cap == 1 || chord >= STEP - 1e-6, "r=" + r + " cap=" + cap + " хорда=" + chord);
        }
    }

    @Test
    void columnKeepsOrderAndStaysInPlace() {
        // пять машин столбиком через 6 px (площадки в мейне при мелком зуме): столбик раздвигается вдоль себя,
        // верхняя остаётся верхней, общий центр не уезжает, вбок никто не уходит
        int[] xs = {300, 300, 300, 300, 300}, ys = {200, 206, 212, 218, 224};
        var r = MapIconSpread.layout(xs, ys, SIZE, GAP, 0, FAR, FAR);
        assertSpaced(r);
        double cy = 0;
        for (var p : r.icons()) {
            assertEquals(300, p.x(), "столбик остаётся столбиком: " + p);
            cy += p.y();
        }
        assertEquals(212, cy / 5, 1.0, "центр столбика на месте");
        for (int i = 1; i < 5; i++) {
            assertTrue(r.icons().get(i).y() > r.icons().get(i - 1).y(), "порядок сверху вниз: " + r.icons());
        }
    }

    @Test
    void rowKeepsOrder() {
        int[] xs = {100, 108, 116, 124}, ys = {50, 50, 50, 50};
        var r = MapIconSpread.layout(xs, ys, SIZE, GAP, 0, FAR, FAR);
        assertSpaced(r);
        for (int i = 0; i < 4; i++) assertEquals(50, r.icons().get(i).y());
        for (int i = 1; i < 4; i++)
            assertTrue(r.icons().get(i).x() > r.icons().get(i - 1).x());
    }

    @Test
    void stackUnderObstacleIsNotThrownAway() {
        // пять машин в одной точке, над ними подпись мейна: значки уходят от неё на наименьшее расстояние, а не
        // кольцами вниз (раньше занятый верх перекидывал всю стопку на второе кольцо)
        int[] xs = {400, 400, 400, 400, 400}, ys = {300, 300, 300, 300, 300};
        List<int[]> obs = List.<int[]>of(new int[] {390, 270, 410, 292});
        var r = MapIconSpread.layout(xs, ys, SIZE, GAP, 0, FAR, FAR, obs, null);
        assertSpaced(r);
        for (var p : r.icons()) {
            assertTrue(Math.hypot(p.x() - 400, p.y() - 300) <= 2 * STEP, "значок далеко от стоянки: " + p);
        }
    }

    @Test
    void neighboursMoveAwayFromEachOtherNotAcross() {
        // верхняя пара и нижняя пара: каждый значок остаётся на своей стороне общего центра
        int[] xs = {200, 210, 200, 210}, ys = {100, 100, 110, 110};
        var r = MapIconSpread.layout(xs, ys, SIZE, GAP, 0, FAR, FAR);
        assertSpaced(r);
        var ic = r.icons();
        assertTrue(ic.get(0).y() < ic.get(2).y() && ic.get(1).y() < ic.get(3).y(), "верх остаётся верхом: " + ic);
        assertTrue(ic.get(0).x() < ic.get(1).x() && ic.get(2).x() < ic.get(3).x(), "лево остаётся левом: " + ic);
    }

    @Test
    void pinnedIconStaysOnItsPoint() {
        // машина игрока среди стопки: её значок ровно на месте (под стрелкой), остальные — вокруг
        int[] xs = {400, 401, 400, 399, 400}, ys = {300, 300, 301, 300, 299};
        for (int pin = 0; pin < 5; pin++) {
            var r = MapIconSpread.layout(xs, ys, SIZE, GAP, 0, FAR, FAR, List.of(), null, pin);
            assertSpaced(r);
            var p = r.icons().get(pin);
            assertEquals(xs[pin], p.x(), "pin=" + pin);
            assertEquals(ys[pin], p.y(), "pin=" + pin);
            assertFalse(p.moved());
        }
    }

    @Test
    void collapsedGroupWithPinShowsPinnedOnItsPoint() {
        int[] xs = new int[10], ys = new int[10];
        Arrays.fill(xs, 400);
        Arrays.fill(ys, 300);
        xs[3] = 403;
        var r = MapIconSpread.layout(xs, ys, SIZE, GAP, 8, FAR, FAR, List.of(), null, 3);
        var g = r.groups().get(0);
        assertTrue(g.collapsed());
        assertEquals(3, g.members()[0], "свёрнутая группа показывает машину игрока");
        assertEquals(1, r.icons().size());
        assertEquals(403, r.icons().get(0).x());
        assertEquals(300, r.icons().get(0).y());
    }

    @Test
    void neighbourOfPinnedFoldsIntoItInsteadOfJumpingAStepAway() {
        // своя машина закреплена, вторая — в 3 px: развести — сосед ушёл бы на целый шаг (40+ блоков на мелком зуме)
        var r = MapIconSpread.layout(
                new int[] {400, 403}, new int[] {300, 300}, SIZE, GAP, 8, FAR, FAR, List.of(), null, 0);
        assertTrue(r.groups().get(0).collapsed());
        assertEquals(1, r.icons().size());
        assertEquals(400, r.icons().get(0).x(), "значок — своя машина на своей точке");
        // без закрепа пара не сворачивается: каждая уходит на полшага, середина пары на месте
        var free = MapIconSpread.layout(new int[] {400, 403}, new int[] {300, 300}, SIZE, GAP, 8, FAR, FAR);
        assertFalse(free.groups().get(0).collapsed());
    }

    @Test
    void collapsedIconStandsOnARealVehicle() {
        // стопка больше порога вытянута дугой: середина (среднее точек) пустая — значок встаёт на машину, ближайшую к
        // середине
        int[] xs = {500, 503, 507, 511, 514}, ys = {500, 504, 506, 504, 500};
        var r = MapIconSpread.layout(xs, ys, SIZE, GAP, 3, FAR, FAR);
        assertTrue(r.groups().get(0).collapsed());
        var p = r.icons().get(0);
        assertEquals(2, p.index());
        assertEquals(507, p.x());
        assertEquals(506, p.y());
        assertFalse(p.moved());
    }

    @Test
    void collapseHoldsWithMarginSoConvoyDoesNotBlink() {
        // три машины в ряд: при 4 px между ними разведение уводит крайние на 12 px — ниже порога, не свёрнуты
        int[] xs = {500, 504, 508}, ys = {500, 500, 500};
        var fresh = MapIconSpread.layout(xs, ys, SIZE, GAP, 8, FAR, FAR, List.of(), null, -1, null);
        assertFalse(fresh.groups().get(0).crowded());
        // но свёрнутая кадром раньше (машины были плотнее) держится, пока сдвиг не станет меньше запаса
        boolean[] was = {true, true, true};
        var held = MapIconSpread.layout(xs, ys, SIZE, GAP, 8, FAR, FAR, List.of(), null, -1, was);
        assertTrue(held.groups().get(0).crowded());
        assertTrue(held.groups().get(0).collapsed());
        assertEquals(1, held.icons().size());
        // разъехались — разворачивается и с памятью
        int[] wide = {500, 509, 518};
        var apart = MapIconSpread.layout(wide, ys, SIZE, GAP, 8, FAR, FAR, List.of(), null, -1, was);
        assertFalse(apart.groups().get(0).crowded());
        assertEquals(3, apart.icons().size());
    }

    @Test
    void crowdThatWouldSpreadFarCollapses() {
        // пять машин мейна в 2–4 px (мелкий зум): развести — ~шаг и дальше от мест; свёрнуты в значок с числом
        int[] xs = {500, 502, 504, 501, 503}, ys = {500, 501, 500, 503, 503};
        var shut = MapIconSpread.layout(xs, ys, SIZE, GAP, 8, FAR, FAR);
        assertEquals(1, shut.groups().size());
        assertTrue(shut.groups().get(0).collapsed());
        assertEquals(1, shut.icons().size());
        // пара и тройка в полшага — разводятся (сдвиг меньше шага), не сворачиваются
        var pair = MapIconSpread.layout(new int[] {500, 506}, new int[] {500, 500}, SIZE, GAP, 8, FAR, FAR);
        assertFalse(pair.groups().get(0).collapsed());
        var three = MapIconSpread.layout(new int[] {500, 508, 504}, new int[] {500, 500, 507}, SIZE, GAP, 8, FAR, FAR);
        assertFalse(three.groups().get(0).collapsed());
        // курсор раскрывает
        var open = MapIconSpread.layout(xs, ys, SIZE, GAP, 8, 502, 501);
        assertEquals(5, open.icons().size());
        assertSpaced(open);
    }

    // ---- живая раскладка мейнов «Такмачки» (maps/takmachka/map_config.json): спавн команды и площадки техники

    /** {спавн x, z, площадки x, z, …} — режимы warmup, micro и AAS обеих команд. */
    private static final int[][] TAKMACHKA = {
        {640, -100, 618, -113, 618, -100, 618, -87}, // warmup RED (стенд 03.12: 3 машины у MAIN)
        {-20, -260, 2, -273, 2, -260, 2, -247}, // warmup BLUE
        {250, -720, 243, -700, 257, -700}, // micro BLUE
        {540, 570, 533, 550, 547, 550}, // micro RED
        {
            -1131, -812, -1145, -837, -1145, -848, -1066, -813, -1073, -813, -1183, -844, -1183, -834, -1183, -824,
            -1183, -814, -1183, -804, -1086, -846, -1067, -846, -1112, -872
        }, // AAS BLUE: 9 наземных + 3 воздушных
        {
            1108, 831, 1123, 890, 1057, 890, 1043, 832, 1050, 832, 1160, 862, 1160, 852, 1160, 842, 1160, 832, 1160,
            822, 1063, 864, 1044, 864, 1089, 930
        } // AAS RED
    };

    @Test
    void takmachkaMainsNeitherOverlapEachOtherNorMainIcon() {
        // масштабы: карта M/K при разных зумах (стенд: Разминка ≈2,6 блока/px, деплой «Зум 3.0», AAS целиком ≈6)
        double[] bpps = {0.5, 1.0, 1.7, 2.6, 4.0, 6.0, 9.0};
        for (int[] c : TAKMACHKA) {
            for (double bpp : bpps) {
                int sx = 400, sy = 300; // спавн в центре экрана карты
                int n = (c.length - 2) / 2;
                int[] xs = new int[n], ys = new int[n];
                for (int i = 0; i < n; i++) {
                    xs[i] = sx + (int) Math.round((c[2 + 2 * i] - c[0]) / bpp);
                    ys[i] = sy + (int) Math.round((c[3 + 2 * i] - c[1]) / bpp);
                }
                // значок мейна 12×12, флаг 16×9 и подпись MAIN под ним — как SquadMapRenderer.blockMainBases;
                // своя стрелка на спавне (10×10)
                List<int[]> obstacles = List.of(
                        new int[] {sx - 9, sy - 7, sx + 9, sy + 13}, new int[] {sx - 5, sy - 5, sx + 5, sy + 5});
                for (int collapse : new int[] {0, 8}) {
                    var r = MapIconSpread.layout(
                            xs, ys, SIZE, GAP, collapse, FAR, FAR, obstacles, new int[] {0, 0, 800, 600});
                    String ctx = "спавн " + c[0] + "," + c[1] + " bpp=" + bpp + " collapse=" + collapse;
                    assertSpaced(r, ctx);
                    for (var p : r.icons()) {
                        for (int[] o : obstacles) {
                            boolean hit = p.x() - SIZE / 2 < o[2]
                                    && p.x() + SIZE / 2 > o[0]
                                    && p.y() - SIZE / 2 < o[3]
                                    && p.y() + SIZE / 2 > o[1];
                            assertFalse(hit, ctx + ": значок " + p + " на мейне " + Arrays.toString(o));
                        }
                    }
                    int expect = 0;
                    for (var g : r.groups()) expect += g.collapsed() ? 1 : g.members().length;
                    expect += n
                            - r.groups().stream()
                                    .mapToInt(g -> g.members().length)
                                    .sum();
                    assertEquals(expect, r.icons().size(), ctx);
                }
            }
        }
    }

    @Test
    void loneIconOnObstacleMovesAside() {
        var r = MapIconSpread.layout(
                new int[] {100}, new int[] {100}, SIZE, GAP, 8, FAR, FAR, List.of(new int[] {95, 95, 105, 105}), null);
        var p = r.icons().get(0);
        assertTrue(p.moved());
        assertTrue(
                p.x() - SIZE / 2 >= 105 || p.x() + SIZE / 2 <= 95 || p.y() - SIZE / 2 >= 105 || p.y() + SIZE / 2 <= 95);
    }

    /** Центры значков не ближе шага (минус округление до пикселя). */
    private static void assertSpaced(MapIconSpread.Result r, String ctx) {
        var ic = r.icons();
        for (int i = 0; i < ic.size(); i++) {
            for (int j = i + 1; j < ic.size(); j++) {
                double d = Math.hypot(
                        ic.get(i).x() - ic.get(j).x(), ic.get(i).y() - ic.get(j).y());
                assertTrue(d >= STEP - 1.5, ctx + ": значки " + ic.get(i) + " и " + ic.get(j) + " d=" + d);
            }
        }
    }

    /** Центры значков не ближе шага (минус округление до пикселя). */
    private static void assertSpaced(MapIconSpread.Result r) {
        var ic = r.icons();
        for (int i = 0; i < ic.size(); i++) {
            for (int j = i + 1; j < ic.size(); j++) {
                double d = Math.hypot(
                        ic.get(i).x() - ic.get(j).x(), ic.get(i).y() - ic.get(j).y());
                assertTrue(d >= STEP - 1.5, "значки " + ic.get(i) + " и " + ic.get(j) + " d=" + d);
            }
        }
    }
}
