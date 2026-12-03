package com.pigeostudios.pwp.warfare.hud;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pwp.coreclient.ui.layout.DenseScale;
import com.pwp.coreclient.ui.layout.GridGuide;
import com.pwp.coreclient.ui.layout.Rect;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Табло Tab «как Squad» (F_0655_tab_scoreboard.jpg) на окнах 854×480 … 3840×2160 при GUI 2/3/4: экран рисуется в
 * масштабе плотного экрана ({@link DenseScale}), колонки равные, ничего не налезает и не выходит за поле, ник читается,
 * строки и «…и ещё N» помещаются в список.
 */
class ScoreboardLayoutTest {
    // шрифт Minecraft: строка 9, ~6 px на символ
    private static final int LH = 9;
    private static final int CH = 6;
    private static final ScoreboardLayout.Metrics M =
            new ScoreboardLayout.Metrics(2 * CH, 16 * CH, 13 * CH, LH, 8 * CH, 18 * CH, LH, 4 * CH, 4 * CH, 6);

    private static final int[][] WINDOWS = {
        {854, 480}, {1280, 720}, {1366, 768}, {1600, 900}, {1920, 1080}, {2560, 1440}, {3840, 2160}
    };

    /** GUI scale как в Minecraft: не больше запрошенного и пока экран ≥ 320×240. */
    private static int guiScale(int w, int h, int wanted) {
        int s = 1;
        while (s < wanted && w / (s + 1) >= 320 && h / (s + 1) >= 240) s++;
        return s;
    }

    /** Размер плотного экрана табло: окно / масштаб {@link DenseScale}. */
    private record Screen(String name, int w, int h) {}

    private static List<Screen> screens() {
        List<Screen> out = new ArrayList<>();
        for (int[] win : WINDOWS) {
            for (int gui = 2; gui <= 4; gui++) {
                int s = guiScale(win[0], win[1], gui);
                int dense = (int) DenseScale.target(s, win[0], win[1]);
                out.add(new Screen(
                        win[0] + "x" + win[1] + " GUI" + gui,
                        (win[0] + dense - 1) / dense,
                        (win[1] + dense - 1) / dense));
            }
        }
        return out;
    }

    private static ScoreboardLayout.Frame frame(Screen s) {
        int timerW = 8 * CH * 2 + LH * 2 + 4;
        return ScoreboardLayout.frame(s.w(), s.h(), LH, 2 * LH, timerW, ScoreboardLayout.minDetailed(M));
    }

    private static void inside(String name, Rect inner, Rect outer) {
        if (inner.w() == 0 || inner.h() == 0) return;
        assertTrue(
                inner.x() >= outer.x()
                        && inner.y() >= outer.y()
                        && inner.right() <= outer.right()
                        && inner.bottom() <= outer.bottom(),
                name + ": " + inner + " вне " + outer);
    }

    @Test
    void frameTwoEqualColumnsInsideMarginsEverywhere() {
        for (Screen s : screens()) {
            ScoreboardLayout.Frame f = frame(s);
            int m = GridGuide.margin(s.w());
            Rect field = Rect.of(m, m, s.w() - 2 * m, s.h() - 2 * m);
            assertFalse(f.stacked(), s.name() + ": колонки не встали рядом");
            assertTrue(Math.abs(f.left().w() - f.right().w()) <= 1, s.name() + ": колонки неравные");
            for (Rect r : List.of(
                    f.title(), f.timer(), f.left(), f.right(), f.leftBand(), f.leftFaction(), f.leftList(), f.footer()))
                inside(s.name(), r, field);
            assertFalse(f.title().intersects(f.timer()), s.name() + ": заголовок на времени");
            assertFalse(f.left().intersects(f.right()), s.name() + ": колонки налезают");
            assertFalse(f.left().intersects(f.footer()), s.name() + ": список на подвале");
            assertFalse(f.title().intersects(f.left()), s.name() + ": шапка на колонке");
            assertTrue(f.leftBand().bottom() <= f.leftFaction().y(), s.name());
            assertTrue(f.leftFaction().bottom() <= f.leftList().y(), s.name());
            assertTrue(f.leftList().bottom() <= Math.round(s.h() * ScoreboardLayout.LIST_BOTTOM_FRACTION), s.name());
            assertTrue(f.leftList().h() >= 6 * (LH + ScoreboardLayout.ROW_PAD), s.name() + ": список ниже 6 строк");
            // подвал: две строки (подпись и значение)
            assertTrue(f.footer().h() >= 2 * LH, s.name());
        }
    }

    @Test
    void squadProportionsAtGuiTwo() {
        // 1920×1080 → 960×540: полосы команд с 15 % высоты, стык колонок около середины (Squad 48,4 / 50,6 %)
        ScoreboardLayout.Frame f = frame(new Screen("960", 960, 540));
        assertEquals(
                Math.round(540 * ScoreboardLayout.TOP_FRACTION), f.leftBand().y(), 1);
        assertTrue(
                Math.abs(f.left().right() / 960.0 - 0.484) < 0.02,
                "правый край своей " + f.left().right());
        assertTrue(
                Math.abs(f.right().x() / 960.0 - 0.506) < 0.02,
                "левый край врага " + f.right().x());
        // строка игрока как у Squad — 3,5 % высоты
        assertEquals(19, ScoreboardLayout.preferredRow(540, LH));
        assertEquals(LH + ScoreboardLayout.ROW_PAD, ScoreboardLayout.preferredRow(240, LH));
        assertEquals(ScoreboardLayout.ROW_MAX, ScoreboardLayout.preferredRow(2160, LH));
    }

    @Test
    void detailedColumnsNeverOverlapAndNickReadable() {
        for (Screen s : screens()) {
            ScoreboardLayout.Frame f = frame(s);
            int w = f.left().w();
            ScoreboardLayout.Columns c = ScoreboardLayout.detailed(w, M);
            String n = s.name() + " w=" + w;
            assertTrue(c.nameW() >= M.nickMin(), n + ": ник " + c.nameW());
            assertTrue(c.pingX() + M.ping() <= w, n + ": пинг за краем");
            assertTrue(c.scoreX() >= 0 && c.stateX() >= 0, n + ": очки и состояние видны всегда");
            int end = c.nameX() + c.nameW();
            assertTrue(c.tagX() + M.tag() <= c.nameX(), n + ": тег на нике");
            int[][] cols = {
                {c.badgeX(), M.badge()},
                {c.roleX(), c.roleW()},
                {c.stateX(), M.state()},
                {c.revivesX(), M.num()},
                {c.scoreX(), M.num()},
                {c.pingX(), M.ping()}
            };
            for (int[] col : cols) {
                if (col[0] < 0) continue;
                assertTrue(col[0] >= end, n + ": колонка " + col[0] + " налезает на " + end);
                end = col[0] + col[1];
            }
            ScoreboardLayout.Columns b = ScoreboardLayout.brief(f.right().w(), M);
            assertTrue(b.nameW() >= M.nickMin(), n + ": ник врага");
            assertTrue(b.nameX() + b.nameW() <= b.pingX(), n + ": ник врага на пинге");
            assertEquals(-1, b.scoreX(), "про врага — только ник и пинг");
        }
    }

    @Test
    void wideShowsAllAndNarrowHidesRoleFirst() {
        ScoreboardLayout.Columns wide = ScoreboardLayout.detailed(
                frame(new Screen("960", 960, 540)).left().w(), M);
        assertTrue(wide.showRole() && wide.badgeX() >= 0 && wide.revivesX() >= 0);
        assertTrue(wide.nameW() >= M.nick());
        // узко: сначала роль, затем ранг, оживления — пока ник не короче минимума
        int noRole = M.tag()
                + M.gap()
                + M.nick()
                + M.gap()
                + M.badge()
                + M.gap()
                + M.state()
                + M.gap()
                + 2 * (M.num() + M.gap())
                + M.ping();
        ScoreboardLayout.Columns c = ScoreboardLayout.detailed(noRole, M);
        assertFalse(c.showRole());
        assertTrue(c.badgeX() >= 0 && c.revivesX() >= 0);
        assertEquals(M.nick(), c.nameW());
        ScoreboardLayout.Columns tight = ScoreboardLayout.detailed(ScoreboardLayout.minDetailed(M), M);
        assertEquals(-1, tight.revivesX());
        assertEquals(-1, tight.badgeX());
        assertTrue(tight.nameW() >= M.nickMin());
    }

    private static List<ScoreboardLayout.Squad> squads(int count, int size, int mine) {
        List<ScoreboardLayout.Squad> out = new ArrayList<>();
        for (int i = 0; i < count; i++) out.add(new ScoreboardLayout.Squad(size, i == mine));
        return out;
    }

    private static void checkPlan(String n, ScoreboardLayout.Plan p, int availH, List<ScoreboardLayout.Squad> sq) {
        assertTrue(
                p.rows() * p.rowH() <= availH, n + ": строки не влезли " + p.rows() + "×" + p.rowH() + " > " + availH);
        int accounted = p.hiddenPlayers();
        for (int i = 0; i < sq.size(); i++) {
            if (sq.get(i).mine()) assertFalse(p.collapsed()[i], n + ": свой отряд свёрнут");
            if (p.headerShown()[i] && p.collapsed()[i]) accounted += sq.get(i).members();
            else accounted += p.membersShown()[i];
            if (!p.headerShown()[i]) assertEquals(0, p.membersShown()[i], n + ": бойцы без строки отряда");
        }
        int total = sq.stream().mapToInt(ScoreboardLayout.Squad::members).sum();
        assertEquals(total, accounted, n + ": игроки потерялись");
        assertEquals(p.hiddenPlayers() > 0, p.moreLine(), n + ": «…и ещё N» без места или лишняя");
    }

    @Test
    void ownListFitsGrowsShrinksCollapsesThenMore() {
        for (Screen s : screens()) {
            ScoreboardLayout.Frame f = frame(s);
            int availH = f.leftList().h();
            int pref = ScoreboardLayout.preferredRow(s.h(), LH);
            int min = LH + ScoreboardLayout.ROW_PAD;
            for (int[] c : new int[][] {{3, 4}, {6, 9}, {10, 9}, {1, 50}, {0, 0}}) {
                List<ScoreboardLayout.Squad> sq = squads(c[0], c[1], c[0] / 2);
                ScoreboardLayout.Plan p = ScoreboardLayout.plan(availH, min, pref, sq);
                checkPlan(s.name() + " " + c[0] + "×" + c[1], p, availH, sq);
                assertTrue(p.rowH() >= min && p.rowH() <= pref, s.name());
            }
        }
    }

    @Test
    void planOrderOfMeasures() {
        assertEquals(19, ScoreboardLayout.fitRow(400, 12, 19, 9));
        assertEquals(13, ScoreboardLayout.fitRow(120, 12, 19, 9));
        assertEquals(12, ScoreboardLayout.fitRow(50, 12, 19, 9));
        // мало строк — строка как у Squad
        List<ScoreboardLayout.Squad> few = squads(2, 3, 0);
        ScoreboardLayout.Plan p = ScoreboardLayout.plan(400, 12, 19, few);
        assertEquals(19, p.rowH());
        assertFalse(p.moreLine());
        // 8 строк в 120 px: строка ужимается до 15
        assertEquals(15, ScoreboardLayout.plan(120, 12, 19, few).rowH());
        // 6 отрядов по 9 (60 строк) в 300 px: строка минимальна, чужие свёрнуты снизу, свой (0) раскрыт
        List<ScoreboardLayout.Squad> many = squads(6, 9, 0);
        ScoreboardLayout.Plan c = ScoreboardLayout.plan(300, 12, 19, many);
        assertEquals(12, c.rowH());
        assertFalse(c.collapsed()[0]);
        assertTrue(c.collapsed()[5]);
        assertFalse(c.moreLine());
        // совсем тесно: «…и ещё N» на оставленной строке
        ScoreboardLayout.Plan t = ScoreboardLayout.plan(60, 12, 19, many);
        assertTrue(t.moreLine());
        assertTrue(t.rows() <= 5);
    }

    @Test
    void enemyListSplitsIntoSubColumnsAndReservesMore() {
        for (Screen s : screens()) {
            ScoreboardLayout.Frame f = frame(s);
            int rowH = LH + ScoreboardLayout.ROW_PAD;
            for (int players : new int[] {0, 9, 50, 100}) {
                ScoreboardLayout.EnemyPlan e =
                        ScoreboardLayout.enemyPlan(f.rightList().h(), f.right().w(), rowH, players, M);
                String n = s.name() + " враг " + players;
                assertEquals(players, e.shown() + e.hidden(), n);
                assertTrue(e.shown() + (e.hidden() > 0 ? 1 : 0) <= e.perColumn() * e.subColumns(), n + ": не влезло");
                int last = e.subX(e.subColumns() - 1, 2 * M.gap()) + e.subW();
                assertTrue(last <= f.right().w(), n + ": подколонка за краем");
                if (e.subColumns() > 1) assertTrue(e.subW() >= ScoreboardLayout.minBrief(M), n + ": узкая подколонка");
            }
        }
        // 50 врагов в 240 px по 12, колонка 240 (влезают две подколонки по 20): 40 мест — 39 ников и «…и ещё 11»
        ScoreboardLayout.EnemyPlan e = ScoreboardLayout.enemyPlan(240, 240, 12, 50, M);
        assertEquals(2, e.subColumns());
        assertEquals(39, e.shown());
        assertEquals(11, e.hidden());
    }

    @Test
    void footerCellsRightAlignedDropFromLeft() {
        Rect foot = Rect.of(10, 100, 300, 20);
        Rect[] c = ScoreboardLayout.footerCells(foot, 12, 80, 60, 50);
        assertEquals(foot.right(), c[2].right());
        assertTrue(c[1].right() + 12 <= c[2].x());
        assertTrue(c[0].right() + 12 <= c[1].x());
        Rect[] narrow = ScoreboardLayout.footerCells(Rect.of(0, 0, 130, 20), 12, 80, 60, 50);
        assertEquals(0, narrow[0].w());
        assertTrue(narrow[1].w() > 0 && narrow[2].w() > 0);
        assertTrue(narrow[1].x() >= 0);
    }

    @Test
    void bandInfoRightAndCapped() {
        Rect band = Rect.of(0, 0, 400, 14);
        Rect r = ScoreboardLayout.bandInfo(band, 100);
        assertEquals(400, r.right());
        assertEquals(112, r.w());
        assertTrue(ScoreboardLayout.bandInfo(band, 1000).w() <= Math.round(400 * ScoreboardLayout.BAND_INFO_MAX));
    }
}
