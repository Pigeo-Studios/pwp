package com.pwp.coreclient.ui.layout;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Режим «снаряжение» экрана K (Squad J_0019 / A_2149): без наложений, четыре строки цифр, боец крупно, окно плиток. */
class DeployKitLayoutTest {
    /** Окна 854×480…3840×2160 при GUI 2 (экран K плотный). */
    private static final int[][] WINDOWS = {{427, 240}, {640, 360}, {960, 540}, {1280, 720}, {1920, 1080}};

    private static DeployLayout.Result kit(int w, int h) {
        return DeployLayout.compute(w, h, 18, 130, 60, 158, 5, true, true, false);
    }

    private static boolean overlap(Rect a, Rect b) {
        return a.w() > 0 && a.h() > 0 && b.w() > 0 && b.h() > 0 && a.intersects(b);
    }

    private static void inside(Rect outer, Rect r, String what) {
        if (r.w() <= 0 || r.h() <= 0) return;
        assertTrue(
                r.x() >= outer.x() && r.y() >= outer.y() && r.right() <= outer.right() && r.bottom() <= outer.bottom(),
                what + " за панелью: " + r + " в " + outer);
    }

    @Test
    void loadoutBlocksDoNotOverlapAndFourStatRows() {
        for (int[] s : WINDOWS) {
            Rect area = kit(s[0], s[1]).loadout();
            var l = DeployKitLayout.loadout(area, 9, 7);
            List<Rect> blocks = new ArrayList<>(List.of(
                    l.primaryLabel(),
                    l.primaryName(),
                    l.primaryBox(),
                    l.sideLabel(),
                    l.sideBox(),
                    l.specialLabel(),
                    l.specialBox(),
                    l.packLabel(),
                    l.statsRule(),
                    l.statsTitle()));
            blocks.addAll(l.packCells());
            blocks.addAll(l.statRows());
            for (int i = 0; i < blocks.size(); i++) {
                inside(area, blocks.get(i), s[0] + "x" + s[1] + " #" + i);
                for (int j = i + 1; j < blocks.size(); j++)
                    assertFalse(overlap(blocks.get(i), blocks.get(j)), s[0] + "x" + s[1] + " " + i + "↔" + j);
            }
            // минимальное окно 854×480 — тесно; с 1280×720 (GUI 2) и выше — все четыре строки цифр и весь рюкзак
            if (s[1] >= 360) {
                assertEquals(DeployKitLayout.STAT_ROWS, l.statRows().size(), s[0] + "x" + s[1]);
                assertEquals(7, l.packCells().size(), s[0] + "x" + s[1] + " рюкзак");
            }
            assertTrue(l.primaryBox().h() >= 22);
        }
    }

    @Test
    void fighterIsTallAndCaptionHoldsThreeLines() {
        for (int[] s : WINDOWS) {
            Rect area = kit(s[0], s[1]).portrait();
            var p = DeployKitLayout.portrait(area, 9, 18);
            for (Rect r : List.of(p.figure(), p.icon(), p.name(), p.rule(), p.desc())) inside(area, r, s[0] + "");
            assertFalse(overlap(p.figure(), p.name()));
            assertFalse(overlap(p.name(), p.rule()));
            assertFalse(overlap(p.rule(), p.desc()));
            assertTrue(p.desc().h() >= DeployKitLayout.DESC_LINES * 10 - 1, "описанию тесно " + s[0]);
            // боец — не меньше половины экрана по высоте (Squad ≈ 62 %), кроме минимального окна
            if (s[1] >= 360)
                assertTrue(
                        p.figure().h() >= s[1] / 2, "боец мелкий: " + p.figure().h() + " из " + s[1]);
            assertEquals(2, p.rule().h());
        }
    }

    @Test
    void variantWindowTwoColumnsAllTilesVisible() {
        for (int[] s : WINDOWS) {
            DeployLayout.Result r = kit(s[0], s[1]);
            Rect over = Rect.of(
                    r.roles().x(),
                    r.roles().y(),
                    r.roles().w(),
                    r.spawns().bottom() - r.roles().y());
            for (int n : new int[] {2, 3, 6, 8}) {
                var v = DeployKitLayout.variants(over, s[0], s[1], n, 9);
                assertTrue(v.window().right() <= s[0] && v.window().bottom() <= over.bottom(), "окно за краем " + s[0]);
                if (s[1] >= 360) assertEquals(n, v.tiles().size(), s[0] + "x" + s[1] + " плиток " + n);
                for (int i = 0; i < v.tiles().size(); i++) {
                    Rect t = v.tiles().get(i);
                    inside(v.window(), t, "плитка");
                    // имя в две строки и силуэт 16 px
                    assertTrue(t.h() >= 2 * 9 + 2 + 16 + 6);
                    for (int j = i + 1; j < v.tiles().size(); j++)
                        assertFalse(overlap(t, v.tiles().get(j)));
                }
                if (v.tiles().size() >= 2)
                    assertEquals(v.tiles().get(0).y(), v.tiles().get(1).y(), "не 2 колонки");
            }
        }
    }
}
