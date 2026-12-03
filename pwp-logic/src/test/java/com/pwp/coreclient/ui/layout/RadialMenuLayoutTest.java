package com.pwp.coreclient.ui.layout;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Радиальное меню «как Squad» (шаблон Ж): число слотов, граница на 12 часах, «назад» слева сверху, значки в кольце без
 * наложений, подсказка и фишки целиком на экране и не на диске — на окнах 854×480…3840×2160 при GUI 2/3/4.
 */
class RadialMenuLayoutTest {
    /** Окна (px) и масштабы GUI; сочетание допустимо, если Minecraft его разрешает (≥ 320×240 GUI). */
    private static final int[][] WINDOWS = {
        {854, 480}, {1280, 720}, {1366, 768}, {1600, 900}, {1920, 1080}, {2560, 1440}, {3440, 1440}, {3840, 2160}
    };

    private static List<int[]> screens() {
        List<int[]> out = new ArrayList<>();
        for (int[] win : WINDOWS)
            for (int gui = 2; gui <= 4; gui++) {
                if (win[0] / gui < 320 || win[1] / gui < 240) continue;
                out.add(new int[] {win[0] / gui, win[1] / gui, gui, win[0], win[1]});
            }
        return out;
    }

    private static String at(int[] s) {
        return s[3] + "×" + s[4] + " GUI " + s[2];
    }

    @Test
    void slotsEvenAtLeastFourBackLast() {
        assertEquals(0, RadialMenuLayout.slots(0, false));
        assertEquals(4, RadialMenuLayout.slots(1, false));
        // D_1153: пять действий ящика — шесть слотов; G_0358: три постройки + «назад» — четыре
        assertEquals(6, RadialMenuLayout.slots(5, false));
        assertEquals(4, RadialMenuLayout.slots(3, true));
        assertEquals(10, RadialMenuLayout.slots(10, false));
        assertEquals(10, RadialMenuLayout.slots(9, true));
        assertEquals(12, RadialMenuLayout.slots(12, false));
        RadialMenuLayout.Ring r = RadialMenuLayout.ring(960, 540, 3, true);
        assertEquals(3, r.backSlot());
        assertEquals(RadialMenuLayout.BACK, r.itemAt(3));
        assertEquals(0, r.itemAt(0));
        RadialMenuLayout.Ring crate = RadialMenuLayout.ring(960, 540, 5, false);
        assertEquals(RadialMenuLayout.EMPTY, crate.itemAt(5));
        assertEquals(-1, crate.backSlot());
    }

    @Test
    void boundaryAtTwelveOClock() {
        RadialMenuLayout.Ring r = RadialMenuLayout.ring(960, 540, 6, false);
        assertEquals(0.0, r.start(0), 1e-9);
        assertEquals(30.0, r.center(0), 1e-9);
        assertEquals(330.0, r.center(5), 1e-9);
        // значок первого слота — справа от вертикали, последнего — слева (пара вокруг 12 часов, как G_0252)
        assertTrue(r.iconAt(0)[0] > r.cx());
        assertTrue(r.iconAt(5)[0] < r.cx());
        assertTrue(r.iconAt(0)[1] < r.cy());
        // четверти (G_0358): «назад» слева сверху
        RadialMenuLayout.Ring q = RadialMenuLayout.ring(960, 540, 3, true);
        int[] back = q.iconAt(q.backSlot());
        assertTrue(back[0] < q.cx() && back[1] < q.cy());
    }

    @Test
    void hitTestFollowsSlots() {
        RadialMenuLayout.Ring r = RadialMenuLayout.ring(960, 540, 6, false);
        // чуть правее 12 часов — слот 0, чуть левее — слот 5, точно вниз — граница 2|3 (180° — начало слота 3)
        assertEquals(0, RadialMenuLayout.slotAt(r, r.cx() + 5, r.cy() - 100, false));
        assertEquals(5, RadialMenuLayout.slotAt(r, r.cx() - 5, r.cy() - 100, false));
        assertEquals(3, RadialMenuLayout.slotAt(r, r.cx(), r.cy() + 100, false));
        // мёртвая зона и центр с действием
        assertEquals(-1, RadialMenuLayout.slotAt(r, r.cx() + 3, r.cy(), false));
        assertEquals(-1, RadialMenuLayout.slotAt(r, r.cx() + r.r0() - 2, r.cy(), true));
        assertEquals(1, RadialMenuLayout.slotAt(r, r.cx() + r.r0() - 2, r.cy() - 1, false));
        // за диском — по направлению (без внешнего предела)
        assertEquals(1, RadialMenuLayout.slotAt(r, r.cx() + 2000, r.cy(), false));
    }

    @Test
    void squadProportions() {
        for (int[] s : screens()) {
            RadialMenuLayout.Ring r = RadialMenuLayout.ring(s[0], s[1], 8, false);
            double d = 2 * r.r1();
            // Ø 50 % высоты (у минимального окна — не меньше прежнего минимума, но в поле экрана)
            assertTrue(Math.abs(d - s[1] * 0.5) <= 1 || r.r1() >= RadialMenuLayout.OUTER_MIN - 0.5, at(s) + " Ø " + d);
            assertEquals(0.56, r.r0() / r.r1(), 0.005, at(s));
        }
    }

    @Test
    void ringIconsInsideAndApart() {
        for (int[] s : screens()) {
            for (int n = 1; n <= 12; n++) {
                for (boolean back : new boolean[] {false, true}) {
                    RadialMenuLayout.Ring r = RadialMenuLayout.ring(s[0], s[1], n, back);
                    Rect screen = Rect.of(
                            RadialMenuLayout.EDGE,
                            RadialMenuLayout.EDGE,
                            s[0] - 2 * RadialMenuLayout.EDGE,
                            s[1] - 2 * RadialMenuLayout.EDGE);
                    Rect b = r.bounds();
                    assertTrue(
                            b.x() >= screen.x()
                                    && b.y() >= screen.y()
                                    && b.right() <= screen.right()
                                    && b.bottom() <= screen.bottom(),
                            at(s) + " диск вне поля: " + b);
                    List<Rect> icons = new ArrayList<>();
                    for (int k = 0; k < r.slots(); k++) {
                        if (r.itemAt(k) == RadialMenuLayout.EMPTY) continue;
                        Rect ic = r.iconRect(k);
                        // все четыре угла значка — внутри кольца (между внутренним и внешним радиусом)
                        int[][] corners = {
                            {ic.x(), ic.y()}, {ic.right(), ic.y()}, {ic.x(), ic.bottom()}, {ic.right(), ic.bottom()}
                        };
                        for (int[] c : corners) {
                            double dist = Math.hypot(c[0] - r.cx(), c[1] - r.cy());
                            assertTrue(
                                    dist >= r.r0() - 1 && dist <= r.r1() + 1,
                                    at(s) + " n=" + n + " значок слота " + k + " вне кольца");
                        }
                        for (Rect o : icons) assertFalse(o.intersects(ic), at(s) + " n=" + n + " значки слиплись");
                        icons.add(ic);
                    }
                }
            }
        }
    }

    @Test
    void hintBesideDiskOnScreenAboveKeys() {
        int[][] sizes = {{150, 40}, {150, 70}, {150, 120}};
        for (int[] s : screens()) {
            RadialMenuLayout.Ring r = RadialMenuLayout.ring(s[0], s[1], 6, true);
            int keys = RadialMenuLayout.keysTop(s[0], s[1]);
            for (int[] hs : sizes) {
                int w = RadialMenuLayout.hintWidth(r, s[0], hs[0]);
                assertTrue(w >= RadialMenuLayout.HINT_MIN_W, at(s) + " подсказка уже " + w);
                Rect h = RadialMenuLayout.hint(r, s[0], s[1], w, hs[1], keys);
                // поле экрана — то же, что меряет LayoutAudit (1,5 %, GridGuide.margin): у края 854 × 480 подсказка
                // выходила за него (OUT_OF_BOUNDS slot3)
                int e = GridGuide.margin(s[0]);
                assertTrue(h.x() >= e && h.right() <= s[0] - e, at(s) + " подсказка вне поля " + h);
                assertTrue(h.y() >= e && h.bottom() <= s[1] - e, at(s) + " подсказка вне поля " + h);
                assertFalse(h.intersects(r.bounds()), at(s) + " подсказка на диске " + h);
                if (RadialMenuLayout.keysFit(r, s[0], s[1]))
                    assertTrue(h.bottom() <= keys, at(s) + " подсказка на строке клавиш");
            }
        }
    }

    @Test
    void hintGoesRightOnWideScreens() {
        RadialMenuLayout.Ring r = RadialMenuLayout.ring(960, 540, 6, false);
        Rect h = RadialMenuLayout.hint(r, 960, 540, 150, 50, RadialMenuLayout.keysTop(960, 540));
        assertTrue(h.x() > r.cx() + r.r1());
        assertTrue(Math.abs(h.centerY() - r.cy()) <= 1);
    }

    @Test
    void chipsAboveDisk() {
        for (int[] s : screens()) {
            RadialMenuLayout.Ring r = RadialMenuLayout.ring(s[0], s[1], 6, false);
            Rect c = RadialMenuLayout.chips(r, s[0], 120, 14);
            assertFalse(c.intersects(r.bounds()), at(s) + " фишки на диске");
            int e = GridGuide.margin(s[0]);
            assertTrue(c.y() >= e && c.x() >= e && c.right() <= s[0] - e, at(s) + " фишки вне поля " + c);
            assertTrue(c.bottom() <= r.cy() - r.r1(), at(s));
        }
    }

    @Test
    void keysRowBelowDiskOnEveryAllowedScreen() {
        for (int[] s : screens()) {
            RadialMenuLayout.Ring r = RadialMenuLayout.ring(s[0], s[1], 6, true);
            assertTrue(RadialMenuLayout.keysFit(r, s[0], s[1]), at(s) + " строка клавиш не помещается под диском");
        }
    }

    @Test
    void keysNeverOverlap() {
        // обе подписи влезают — одна строка; нет — только «выбрать» (назад — значком на диске), без наложения
        assertEquals(2, RadialMenuLayout.keysParts(960, 80, 70, 18));
        assertEquals(1, RadialMenuLayout.keysParts(150, 80, 70, 18));
        assertEquals(1, RadialMenuLayout.keysParts(960, 80, 0, 18));
        assertEquals(0, RadialMenuLayout.keysParts(60, 80, 70, 18));
    }

    @Test
    void centerStackFitsAndCenters() {
        // название в две строки (20) и цена ×1.5 (14): стопка в круге радиуса 40, середина — в центре круга
        RadialMenuLayout.Stack st = RadialMenuLayout.centerStack(100, 40, 2, new int[] {20, 14}, new int[] {50, 30});
        assertTrue(st.fits());
        assertEquals(36, st.total());
        assertEquals(82, st.tops()[0]);
        assertEquals(104, st.tops()[1]);
        // слишком широкая строка у края круга — не вписана
        assertFalse(RadialMenuLayout.centerStack(100, 40, 2, new int[] {20, 14}, new int[] {78, 30})
                .fits());
        // блок 0 высоты пропускается
        RadialMenuLayout.Stack one = RadialMenuLayout.centerStack(100, 40, 2, new int[] {10, 0}, new int[] {40, 0});
        assertEquals(95, one.tops()[0]);
        assertTrue(one.fits());
    }

    @Test
    void centerHoldsLongWordAtFullScaleOnEveryScreen() {
        // slot4: у 854 × 480 (экран 240) Ø 50 % давал круг центра, куда «Construction» (64 px) не входило — ×0,75
        for (int[] s : screens()) {
            RadialMenuLayout.Ring r = RadialMenuLayout.ring(s[0], s[1], 4, true);
            float tr = RadialMenuLayout.textRadius(r);
            assertTrue(
                    RadialCenterText.chordWidth(tr, RadialMenuLayout.LINE_H) >= RadialMenuLayout.CENTER_WORD_MIN,
                    at(s) + " круг центра мал: r=" + tr);
        }
    }

    @Test
    void innerRingIsSegmentedWithVisibleGaps() {
        // Squad: белое кольцо — дуги по слотам с зазорами; зазор виден (≥ 3 px по окружности), но не съедает слот
        for (int[] s : screens()) {
            for (int n : new int[] {4, 6, 8, 10, 12}) {
                RadialMenuLayout.Ring r = RadialMenuLayout.ring(s[0], s[1], n, false);
                double gap = RadialMenuLayout.ringGapDeg(r.r0(), r.step());
                double px = Math.toRadians(gap) * r.r0();
                assertTrue(px >= 3, at(s) + " n=" + n + " зазор " + px + " px");
                assertTrue(gap <= r.step() * 0.25 + 1e-9, at(s) + " зазор шире четверти слота");
                int w = RadialMenuLayout.ringWidth(r.r0());
                assertTrue(w >= 2 && w <= r.thickness() / 6, at(s) + " толщина кольца " + w);
            }
        }
        // 1080p GUI 2 — 3 px, как у Squad (≈6 px окна)
        assertEquals(
                3,
                RadialMenuLayout.ringWidth(
                        RadialMenuLayout.ring(960, 540, 6, false).r0()));
    }
}
