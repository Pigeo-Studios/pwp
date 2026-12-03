package com.pwp.coreclient.ui.layout;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Экран K целиком: все четыре группы ролей видны без прокрутки на ходовых окнах (живая игра 03.12, 1600 × 900 GUI 2:
 * «Специалисты» уезжали под прокрутку). Повторяет два прохода {@code DeployScreen.layout()}: раскладка с оценкой →
 * {@link DeployLayout#rolesMaxH} (три строки спавна — крупно, одна — тесно) → {@link RoleGridLayout#fit} →
 * окончательная раскладка.
 */
class DeployRoleFitTest {
    /** Стандартные роли PWP по группам Squad. */
    private static final int[] PWP = {6, 4, 5, 4};

    /** Шапка колонки + поля {@code flatPanel} (как {@code headerH() + 2·XS} в DeployScreen: 20 + 8). */
    private static final int CHROME = DeployLayout.COLUMN_HEADER + 2 * 4;

    /** Полоса прокрутки, которую сетка оставляет справа ({@code WTheme.SCROLLBAR_W}). */
    private static final int SCROLLBAR = 2;

    private record Fit(DeployLayout.Result layout, RoleGridLayout.Metrics m, int gridW, int gridH, int gridRoom) {}

    private static Fit fit(int w, int h, int spawns) {
        var guess = DeployLayout.compute(w, h, 18, 130, 60, 100, spawns, true, false, false);
        int gridW = Math.max(0, guess.roles().w() - 2 * 4) - SCROLLBAR;
        int middleH = guess.content().bottom() - guess.roles().y();
        int prefer = Math.max(0, DeployLayout.rolesMaxH(middleH, w, 3) - CHROME);
        int max = Math.max(0, DeployLayout.rolesMaxH(middleH, w, 1) - CHROME);
        RoleGridLayout.Metrics m = RoleGridLayout.fit(gridW, prefer, max, PWP, h);
        int gh = RoleGridLayout.height(gridW, PWP, m);
        var r = DeployLayout.compute(w, h, 18, 130, 60, CHROME + gh, spawns, true, false, false);
        return new Fit(r, m, gridW, gh, r.roles().h() - CHROME);
    }

    /** GUI-размеры окон: 854 × 480 (и 1280 × 720 GUI 3), 1600 × 900 GUI 2/3, 1920 × 1080 GUI 2/3, 4K GUI 2. */
    private static final int[][] WINDOWS = {
        {427, 240}, {534, 300}, {640, 360}, {683, 384}, {800, 450}, {960, 540}, {1280, 720}, {1920, 1080}
    };

    @Test
    void allGroupsVisibleWithoutScrolling() {
        for (int[] s : WINDOWS) {
            for (int spawns : new int[] {1, 3, 6}) {
                Fit f = fit(s[0], s[1], spawns);
                String at = s[0] + "×" + s[1] + " спавнов " + spawns + ": " + f.m();
                assertTrue(f.gridH() <= f.gridRoom(), at + " сетка " + f.gridH() + " > места " + f.gridRoom());
                assertTrue(f.m().icon() >= RoleGridLayout.ICON_MIN, at);
                assertTrue(f.layout().spawns().h() >= DeployLayout.spawnsHeight(1), at + " спавну — хотя бы строка");
                assertEquals(
                        4,
                        RoleGridLayout.compute(0, 0, f.gridW(), PWP, f.m())
                                .groups()
                                .size(),
                        at);
            }
        }
    }

    @Test
    void bigWindowsKeepOneRowPerGroupAndReadableIcons() {
        // 1600 × 900 GUI 2 (800 × 450) и крупнее: значок ≥ 16, каждая группа — один ряд (как четыре ряда Squad)
        for (int[] s : new int[][] {{800, 450}, {960, 540}, {1280, 720}, {1920, 1080}}) {
            Fit f = fit(s[0], s[1], 3);
            String at = s[0] + "×" + s[1] + ": " + f.m();
            assertTrue(f.m().icon() >= 16, at);
            assertTrue(RoleGridLayout.perRow(f.gridW(), f.m()) >= 6, at + " группа из 6 ролей — один ряд");
            assertTrue(f.m().gap() >= 2, at + " воздух между значками");
        }
    }

    @Test
    void bigWindowsLeaveSpawnsTheirThreeRows() {
        // крупная сетка не отнимает у точек спавна их обычные три строки
        for (int[] s : new int[][] {{800, 450}, {960, 540}, {1280, 720}, {1920, 1080}}) {
            Fit f = fit(s[0], s[1], 6);
            assertTrue(
                    DeployLayout.spawnRowsIn(f.layout().spawns().h()) >= 3,
                    s[0] + "×" + s[1] + " строк спавна "
                            + DeployLayout.spawnRowsIn(f.layout().spawns().h()));
        }
    }

    @Test
    void fitPrefersBigIconsAndFallsBackToTight() {
        int screenH = 450;
        RoleGridLayout.Metrics base = RoleGridLayout.metrics(screenH);
        // места вдоволь — желаемые размеры
        assertEquals(base, RoleGridLayout.fit(400, 1000, PWP, screenH));
        // места мало — мельче, но всё влезает
        RoleGridLayout.Metrics tight = RoleGridLayout.fit(150, 60, PWP, screenH);
        assertTrue(RoleGridLayout.height(150, PWP, tight) <= 60, tight.toString());
        // «крупно» в своей высоте не влезает — ужимается до общей
        RoleGridLayout.Metrics two = RoleGridLayout.fit(150, 10, 60, PWP, screenH);
        assertTrue(RoleGridLayout.height(150, PWP, two) <= 60, two.toString());
    }
}
