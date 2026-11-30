package com.pigeostudios.pwp.warfare.hud;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Табло Tab на окнах 854×480 … 1920×1080 при GUI 2/3/4, с картой по Tab и без (как тест HudZones на разрешения):
 * колонки не налезают, ник 16 символов читается целиком или почти целиком (перепроверка 30.11, кадры
 * screens/recheck/05a–05d).
 */
class ScoreboardLayoutTest {
    // шрифт Minecraft: ~6 px на символ, «★ » ~10 px
    private static final int CH = 6;
    private static final int NICK16 = 10 + 16 * CH;
    private static final int NICK_MIN = 10 + 13 * CH;
    private static final ScoreboardLayout.Metrics M =
            new ScoreboardLayout.Metrics(NICK16, NICK_MIN, 8 * CH, 18 * CH, 2 * CH, 4 * CH, 4 * CH, 8);

    private static final int[][] WINDOWS = {
        {854, 480}, {1280, 720}, {1366, 768}, {1594, 983}, {1600, 1000}, {1920, 1080}
    };

    /** GUI scale как в Minecraft: не больше запрошенного и пока экран ≥ 320×240. */
    private static int scale(int w, int h, int wanted) {
        int s = 1;
        while (s < wanted && w / (s + 1) >= 320 && h / (s + 1) >= 240) s++;
        return s;
    }

    /** Копия WarfareOverlay.sideMapX при размере карты 100% (по умолчанию). */
    private static int sideMapX(int sw, int sh) {
        int size = (int) ((sh - 60) / 1.3F);
        return sw - (size + 30) - 10;
    }

    /** Зритель: игрок команды, модератор-наблюдатель (обе подробные), без команды (обе краткие). */
    private record Case(String name, int panel, boolean left, boolean right) {}

    private static List<Case> cases() {
        List<Case> out = new ArrayList<>();
        for (int[] win : WINDOWS) {
            for (int gui = 2; gui <= 4; gui++) {
                int s = scale(win[0], win[1], gui);
                int sw = (win[0] + s - 1) / s;
                int sh = (win[1] + s - 1) / s;
                for (boolean map : new boolean[] {false, true}) {
                    int w = ScoreboardLayout.panelWidth(sw, map, sideMapX(sw, sh));
                    String n = win[0] + "x" + win[1] + " GUI" + gui + (map ? " карта" : "");
                    out.add(new Case(n, w, true, false));
                    out.add(new Case(n + " наблюдатель", w, true, true));
                    out.add(new Case(n + " без команды", w, false, false));
                }
            }
        }
        return out;
    }

    @Test
    void columnsNeverOverlapAndNickStaysReadable() {
        for (Case c : cases()) {
            int inner = c.panel() - 2 * ScoreboardLayout.PAD;
            var split = ScoreboardLayout.split(inner, c.left(), c.right(), M);
            assertTrue(split.leftW() > 0 && split.rightW() > 0, c.name());
            if (!split.stacked()) {
                assertTrue(split.rightX() >= split.leftW() + ScoreboardLayout.TEAM_GAP, c.name());
                assertTrue(split.rightX() + split.rightW() <= inner, c.name());
            }
            check(c.name() + " левая", columns(c.left(), split.leftW()), split.leftW());
            check(c.name() + " правая", columns(c.right(), split.rightW()), split.rightW());
        }
    }

    private static ScoreboardLayout.Columns columns(boolean detailed, int w) {
        return detailed ? ScoreboardLayout.detailed(w, M) : ScoreboardLayout.brief(w, M);
    }

    private static void check(String name, ScoreboardLayout.Columns c, int w) {
        // ник — целиком или почти (не меньше 13 символов), пинг — всегда в колонке
        assertTrue(c.nameW() >= NICK_MIN, name + ": ник " + c.nameW());
        assertTrue(c.pingX() >= 0 && c.pingX() + M.ping() <= w, name + ": пинг за краем");
        // слева направо: ник, роль, У, С, О, П, очки, пинг — без наложений
        int end = c.nameW();
        int[][] cols = {
            {c.roleX(), c.roleW()},
            {c.kX(), M.num()},
            {c.dX(), M.num()},
            {c.rX(), M.num()},
            {c.aX(), M.num()},
            {c.scoreX(), M.score()},
            {c.pingX(), M.ping()}
        };
        for (int[] col : cols) {
            if (col[0] < 0) continue;
            assertTrue(col[0] >= end, name + ": колонка " + col[0] + " налезает на " + end);
            end = col[0] + col[1];
        }
    }

    @Test
    void wideScreenShowsEverythingAndEnemyIsNarrow() {
        // 1920×1080 GUI 2 без карты: панель 640 — все колонки и ник целиком, враг узкой колонкой
        int inner = 640 - 2 * ScoreboardLayout.PAD;
        var split = ScoreboardLayout.split(inner, true, false, M);
        assertFalse(split.stacked());
        assertEquals(NICK16 + ScoreboardLayout.NAME_INSET + M.gap() + M.ping(), split.rightW());
        assertTrue(split.leftW() > 2 * split.rightW());
        var c = ScoreboardLayout.detailed(split.leftW(), M);
        assertTrue(c.showRole());
        assertTrue(c.pingX() >= 0 && c.kX() >= 0 && c.dX() >= 0 && c.rX() >= 0 && c.aX() >= 0);
        assertTrue(c.nameW() >= NICK16);
        // лишнее место — роли
        assertEquals(M.roleMax(), c.roleW());
    }

    @Test
    void narrowHidesAssistsThenRoleBeforeNickAndKeepsPing() {
        int base = NICK16 + 3 * (M.num() + 8) + M.score() + 8 + M.ping() + 8;
        // узко: пропадают «П» и «Роль», ник и пинг остаются
        var c = ScoreboardLayout.detailed(base + 10, M);
        assertEquals(-1, c.aX());
        assertFalse(c.showRole());
        assertTrue(c.kX() >= 0 && c.dX() >= 0 && c.rX() >= 0 && c.pingX() >= 0);
        assertTrue(c.nameW() >= NICK16);
        // ещё уже: прячутся О, С — но не очки, пинг и не ник меньше минимума
        var tight = ScoreboardLayout.detailed(NICK_MIN + M.num() + 8 + M.score() + 8 + M.ping() + 8, M);
        assertEquals(-1, tight.rX());
        assertEquals(-1, tight.dX());
        assertTrue(tight.kX() >= 0 && tight.scoreX() >= 0 && tight.pingX() >= 0);
        assertTrue(tight.nameW() >= NICK_MIN);
    }

    @Test
    void stacksTeamsWhenTwoColumnsDoNotFit() {
        var split = ScoreboardLayout.split(240, true, false, M);
        assertTrue(split.stacked());
        assertEquals(240, split.leftW());
        assertEquals(240, split.rightW());
    }
}
