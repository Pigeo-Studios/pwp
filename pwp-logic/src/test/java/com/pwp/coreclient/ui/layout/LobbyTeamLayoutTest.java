package com.pwp.coreclient.ui.layout;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Выбор команды расчётом при GUI 2, 3, 4 для окна 1600×1000 (GUI 800×500,
 * 533×333, 400×250) — стенд 30.11: «АВТО» уезжала за нижний край.
 * Константы — как в PWPTheme.Spacing/PWPChrome (pwp-core), шрифт Minecraft 9 px.
 */
class LobbyTeamLayoutTest {
    private static final int[][] GUI = {{800, 500}, {533, 333}, {400, 250}};
    private static final int LH = 9;
    private static final int XXS = 2, XS = 4, SM = 8, MD = 12;

    @Test
    void teamCardsFitInsideScreen() {
        for (int[] gui : GUI) {
            int w = gui[0], h = gui[1];
            Fit.Density d = Fit.Density.of(w, h);
            int m = Fit.fraction(w, 0.06F, 12, 96);
            int vm = d == Fit.Density.COMPACT ? SM : m;
            int areaW = w - 2 * m, areaH = h - 2 * vm;
            int instrH = 2 * LH + 2; // подсказка до двух строк
            int bodyH = areaH - LH - XS - instrH - MD;
            int[] fit = Grid.fitCards(areaW, bodyH, 3, 112, 96, 140, 12, 6);
            int gridH = Grid.height(3, fit[0], 140, 12);
            int gridW = fit[0] * fit[1] + (fit[0] - 1) * 12;
            String at = "GUI " + w + "×" + h + ": ";
            assertTrue(gridH <= bodyH, at + "карточки ниже края: " + gridH + " > " + bodyH);
            assertTrue(gridW <= areaW, at + "карточки шире экрана");
            assertTrue(fit[1] >= 96, at + "карточка уже флага");
        }
        // при GUI 2 карточки прежние (112), при GUI 4 — уже, в один ряд
        assertEquals(112, Grid.fitCards(704, 400, 3, 112, 96, 140, 12, 6)[1]);
        int[] g4 = Grid.fitCards(352, 189, 3, 112, 96, 140, 12, 6);
        assertEquals(3, g4[0]);
        assertTrue(g4[1] < 112);
        // места мало и в ряд не встать — как раньше (сетка в два ряда)
        assertEquals(2, Grid.fitCards(250, 100, 3, 112, 96, 140, 12, 6)[0]);
    }
}
