package com.pwp.coreclient.ui.layout;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pwp.coreclient.lobby.HomeSideLayout;
import org.junit.jupiter.api.Test;

/**
 * Лобби «Главная» (правая колонка) и выбор команды расчётом при GUI 2, 3, 4 для окна 1600×1000 (GUI 800×500,
 * 533×333, 400×250) — стенд 30.11: карточка заданий заходила на «Меню PWP», «АВТО» уезжала за нижний край.
 * Константы — как в PWPTheme.Spacing/PWPChrome (pwp-core), шрифт Minecraft 9 px.
 */
class LobbyTeamLayoutTest {
    private static final int[][] GUI = {{800, 500}, {533, 333}, {400, 250}};
    private static final int LH = 9;
    private static final int XXS = 2, XS = 4, SM = 8, MD = 12;

    /** Область вкладок лобби: PWPLobbyScreen.init (поле, шапка, вкладки, подвал). */
    private static Rect lobbyContent(int w, int h) {
        Fit.Density d = Fit.Density.of(w, h);
        int m = Fit.fraction(w, 0.06F, 12, 96);
        int top = d.pick(18, 24, 28) + (d == Fit.Density.COMPACT ? XS : SM);
        int tabH = d.pick(18, 18, 22);
        int gap = d == Fit.Density.COMPACT ? XS : MD;
        int contentTop = top + tabH + gap;
        int bottom = h - d.pick(14, 18, 18) - gap;
        return Rect.of(m, contentTop, w - 2 * m, bottom - contentTop);
    }

    @Test
    void lobbySideColumnHasNoOverlapsAndKeepsHubButton() {
        for (int[] gui : GUI) {
            Rect area = lobbyContent(gui[0], gui[1]);
            // HomeTabRenderer.layout: две колонки с 340, правая — 32% (не уже 130)
            assertTrue(area.w() >= 340, "GUI " + gui[0] + ": правая колонка должна быть");
            int sideW = Math.max(130, Math.round(area.w() * 0.32F));
            int btnH = Math.min(24, LH + 2 * XS + 2);
            int cardPad = 2 * (SM - 2);
            int profileMin = cardPad + 2 * (LH + XXS) + 2 * (LH + 1);
            int leadersMin = cardPad + LH + XS + 3 * (LH + 1);
            // карточка заданий: высота растёт при узкой колонке (подписи заданий переносятся в 3–4 строки)
            int slotPref = sideW < 140 ? 200 : sideW < 200 ? 165 : 125;
            int slotMin = 66; // заголовок, полоса уровня, «ещё N»
            HomeSideLayout.Parts p =
                    HomeSideLayout.split(area.h(), SM, btnH, 86, profileMin, slotPref, slotMin, leadersMin);
            String at = "GUI " + gui[0] + "×" + gui[1] + " (колонка " + sideW + "×" + area.h() + "): ";
            // кнопка «Меню PWP» целиком внизу, ничего на неё не заходит
            assertEquals(area.h() - btnH, p.hubY(), at + "кнопка не у низа");
            assertTrue(p.contentBottom() + SM <= p.hubY(), at + "карточки заходят на «Меню PWP»");
            // порядок без перекрытий: профиль → задания → лидеры
            assertTrue(p.profileH() >= profileMin, at + "профиль сжат сильнее минимума");
            if (p.slotH() > 0) {
                assertTrue(p.slotY() >= p.profileH() + SM, at + "задания на профиле");
                assertTrue(p.slotH() >= slotMin, at + "задания ниже минимума");
            }
            if (p.leadersH() > 0) {
                assertTrue(p.leadersY() >= (p.slotH() > 0 ? p.slotY() + p.slotH() : p.profileH()) + SM, at);
                assertTrue(p.leadersH() >= leadersMin, at + "лидеры ниже минимума");
            }
            // задания видны при любом GUI (хотя бы сжато)
            assertTrue(p.slotH() > 0, at + "карточка заданий пропала");
        }
        // при GUI 2 видно всё: задания целиком и лидеры
        Rect a2 = lobbyContent(800, 500);
        int side2 = Math.max(130, Math.round(a2.w() * 0.32F));
        HomeSideLayout.Parts p2 = HomeSideLayout.split(a2.h(), SM, 19, 86, 54, 125, 66, 52);
        assertEquals(125, p2.slotH());
        assertTrue(p2.leadersH() > 0, "при GUI 2 лидеры видны, колонка " + side2);
        // при GUI 4 лидеров нет (своя вкладка), задания — сжатые
        Rect a4 = lobbyContent(400, 250);
        HomeSideLayout.Parts p4 = HomeSideLayout.split(a4.h(), SM, 19, 86, 54, 200, 66, 52);
        assertEquals(0, p4.leadersH());
        assertTrue(p4.slotH() < 200);
    }

    @Test
    void sideColumnWithoutSlotGivesRestToLeaders() {
        HomeSideLayout.Parts p = HomeSideLayout.split(300, SM, 19, 86, 54, 0, 0, 52);
        assertEquals(0, p.slotH());
        assertEquals(86 + SM, p.leadersY());
        assertEquals(300 - 19 - SM, p.leadersY() + p.leadersH());
        // крошечная колонка: только кнопка и профиль, без отрицательных высот
        HomeSideLayout.Parts tiny = HomeSideLayout.split(40, SM, 19, 86, 54, 200, 66, 52);
        assertTrue(tiny.profileH() >= 0 && tiny.slotH() == 0 && tiny.leadersH() == 0);
        assertTrue(tiny.profileH() + SM <= tiny.hubY());
    }

    /** Выбор команды: PWPSelectionScreen.init — три карточки 112×140, зазор 12, без кнопки подтверждения. */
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
