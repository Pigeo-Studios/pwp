package com.pwp.coreclient.ui.layout;

import static com.pwp.coreclient.ui.layout.ScreenSizes.CH;
import static com.pwp.coreclient.ui.layout.ScreenSizes.LH;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Этап 4 переписывания UI: экран смерти, итоги, «ранен», выбор команды — раскладки «как Squad» на окнах 854×480 …
 * 3840×2160 при GUI 2/3/4 (обычный и плотный масштаб): всё внутри поля, ничего не пересекается, доли кадра Squad
 * держатся там, где хватает места. Самые длинные строки — ru/uk (≈ en + 40 %).
 */
class StageFourLayoutsTest {
    private static int eventScale(int h) {
        return h < 300 ? 3 : 4; // PWPTheme.Text.EVENT_MIN_H
    }

    @Test
    void deathScreen() {
        // «ВЫ МЕРТВЫ» (9) и uk «ВИ ЗАГИНУЛИ» (11), подпись ru «Открывается меню развёртывания...» (34)
        for (ScreenSizes.Size s : ScreenSizes.all()) {
            for (int titleChars : new int[] {9, 11, 40}) {
                DeathLayout.Result r =
                        DeathLayout.compute(s.w(), s.h(), LH, titleChars * CH, eventScale(s.h()), 2, 34 * CH);
                String n = s.name() + " заголовок " + titleChars;
                Rect field = ScreenSizes.field(s);
                ScreenSizes.inside(n, r.title(), field);
                ScreenSizes.inside(n, r.line(), field);
                ScreenSizes.inside(n, r.subtitle(), field);
                ScreenSizes.disjoint(n, List.of(r.title(), r.line(), r.subtitle()));
                assertTrue(
                        r.title().w() >= titleChars * CH * r.titleScale() || r.titleScale() == 1,
                        n + ": заголовок срезан");
                assertTrue(r.line().w() >= Math.min(r.title().w(), field.w()), n + ": линия короче заголовка");
                // по центру по горизонтали (нечётный остаток — влево)
                assertTrue(Math.abs(r.title().centerX() - s.w() / 2) <= 1, n);
            }
            DeathLayout.Result r = DeathLayout.compute(s.w(), s.h(), LH, 9 * CH, eventScale(s.h()), 2, 34 * CH);
            assertEquals(eventScale(s.h()), r.titleScale(), s.name() + ": «ВЫ МЕРТВЫ» не в роли «событие»");
            assertEquals(1, r.subtitleLines(), s.name());
        }
    }

    @Test
    void victorySummary() {
        int[] tabs = {14 * CH, 10 * CH, 10 * CH, 12 * CH}; // СВОДКА, ВКЛАД, ТАБЛО, ПРОГРЕСС с полями
        for (ScreenSizes.Size s : ScreenSizes.all()) {
            VictoryLayout.Result r =
                    VictoryLayout.compute(s.w(), s.h(), LH, tabs, 18 * CH, 9 * CH, eventScale(s.h()), 16 * CH);
            String n = s.name();
            Rect field = ScreenSizes.field(s);
            List<Rect> all = new ArrayList<>(List.of(r.tabs()));
            all.add(r.countdown());
            all.add(r.duration());
            all.add(r.winner());
            all.addAll(List.of(r.tickets()));
            all.addAll(List.of(r.best()));
            all.add(r.myScore());
            all.add(r.serverLine());
            for (Rect x : all) ScreenSizes.inside(n, x, field);
            ScreenSizes.disjoint(n, all);
            ScreenSizes.inside(n, r.verdict(), r.band());
            ScreenSizes.inside(n, r.degree(), r.band());
            assertTrue(r.verdict().bottom() <= r.degree().y(), n + ": степень на исходе");
            assertTrue(r.band().bottom() <= r.winner().y(), n);
            assertTrue(r.best()[0].h() >= 2 * LH + 4, n + ": карточка лучшего ниже двух строк");
            assertTrue(r.tickets()[0].h() >= 2 * LH, n);
        }
        // 960×540 (GUI 2 на 1920×1080): доли Squad
        VictoryLayout.Result r = VictoryLayout.compute(960, 540, LH, tabs, 18 * CH, 9 * CH, 4, 16 * CH);
        assertEquals(Math.round(540 * VictoryLayout.BAND_TOP), r.band().y(), 1);
        assertEquals(Math.round(540 * VictoryLayout.BAND_BOTTOM), r.band().bottom(), 1);
        assertEquals(Math.round(960 * VictoryLayout.CARD_W), r.best()[1].w(), 1);
        assertEquals(480, r.best()[1].centerX(), 1);
        assertEquals(Math.round(540 * VictoryLayout.BEST_Y), r.best()[0].y(), 1);
        assertEquals(4, r.verdictScale());
        assertEquals(2, r.degreeScale());
    }

    /** Живой экран: две вкладки, четыре лучших, «Продолжить» и вкладка «Вклад» — ничего не накладывается. */
    @Test
    void victoryLive() {
        int[] tabs = {12 * CH, 22 * CH}; // СВОДКА, ВКЛАД И ПРОГРЕСС (uk «ВНЕСОК І ПРОГРЕС») с полями
        for (ScreenSizes.Size s : ScreenSizes.all()) {
            VictoryLayout.Result r = VictoryLayout.compute(
                    s.w(), s.h(), LH, tabs, 16 * CH, 11 * CH, eventScale(s.h()), 18 * CH, 4, 16 * CH);
            String n = s.name();
            Rect field = ScreenSizes.field(s);
            List<Rect> all = new ArrayList<>(List.of(r.tabs()));
            all.add(r.countdown());
            all.add(r.duration());
            all.add(r.winner());
            all.addAll(List.of(r.tickets()));
            all.addAll(List.of(r.best()));
            all.add(r.myScore());
            all.add(r.serverLine());
            all.add(r.continueButton());
            for (Rect x : all) ScreenSizes.inside(n, x, field);
            ScreenSizes.disjoint(n, all);
            assertEquals(4, r.best().length);
            assertTrue(r.best()[0].h() >= 3 * LH + 4, n + ": карточке лучшего не хватает трёх строк");
            assertTrue(r.best()[0].w() >= 9 * CH, n + ": карточка лучшего уже 9 знаков: " + r.best()[0].w());
            assertTrue(
                    r.serverLine().w() >= 120,
                    n + ": строке «что дальше» " + r.serverLine().w());
            // вкладка «Вклад» — между вкладками и нижней строкой
            ScreenSizes.inside(n, r.body(), field);
            List<Rect> bodyRow = new ArrayList<>(List.of(r.tabs()));
            bodyRow.add(r.countdown());
            bodyRow.add(r.body());
            bodyRow.add(r.myScore());
            bodyRow.add(r.serverLine());
            bodyRow.add(r.continueButton());
            ScreenSizes.disjoint(n + " вклад", bodyRow);
            assertTrue(
                    r.body().h() >= 100,
                    n + ": вкладка «Вклад» ниже 100: " + r.body().h());
        }
    }

    @Test
    void downed() {
        for (ScreenSizes.Size s : ScreenSizes.all()) {
            DownedLayout.Result r = DownedLayout.compute(s.w(), s.h(), LH, 16 * CH);
            String n = s.name();
            ScreenSizes.inside(n, r.panel(), ScreenSizes.field(s));
            for (Rect x : List.of(r.ring(), r.ally(), r.cause(), r.timer(), r.giveUp(), r.callMedic()))
                ScreenSizes.inside(n, x, r.panel());
            ScreenSizes.disjoint(n, List.of(r.ring(), r.ally(), r.cause(), r.timer(), r.giveUp(), r.callMedic()));
            assertEquals(r.giveUp().w(), r.callMedic().w(), n + ": кнопки не равны");
            assertTrue(r.callMedic().x() > r.giveUp().x(), n + ": действие не справа");
            assertTrue(r.giveUp().w() >= 16 * CH || r.panel().w() < 2 * 16 * CH + 24, n + ": кнопка уже подписи");
        }
        DownedLayout.Result r = DownedLayout.compute(960, 540, LH, 16 * CH);
        assertEquals(480, r.panel().centerX(), 1);
        assertTrue(
                Math.abs(r.panel().y() / 540.0 - DownedLayout.PANEL_Y) < 0.02,
                "верх блока " + r.panel().y());
    }

    @Test
    void teamSelect() {
        for (ScreenSizes.Size s : ScreenSizes.all()) {
            TeamSelectLayout.Result r = TeamSelectLayout.compute(s.w(), s.h(), LH, 2 * LH, 22 * CH, 10 * CH, 5 * CH);
            String n = s.name();
            Rect field = ScreenSizes.field(s);
            List<Rect> top = List.of(r.title(), r.info(), r.cards()[0], r.cards()[1], r.auto(), r.next(), r.message());
            for (Rect x : top) ScreenSizes.inside(n, x, field);
            ScreenSizes.disjoint(n, top);
            // подсказка «сменить позже — меню K» в две строки: ≥ 150 px (≈ 25 знаков) на любом окне
            assertTrue(
                    r.message().w() >= 150,
                    n + ": строке подсказки " + r.message().w());
            for (int i = 0; i < 2; i++) {
                ScreenSizes.inside(n, r.strips()[i], r.cards()[i]);
                ScreenSizes.inside(n, r.counts()[i], r.cards()[i]);
                assertTrue(!r.counts()[i].intersects(r.strips()[i]), n);
            }
            assertTrue(Math.abs(r.cards()[0].w() - r.cards()[1].w()) <= 1, n + ": карточки неравные");
            assertTrue(
                    r.next().right() == field.right() && r.next().bottom() == field.bottom(),
                    n + ": «Дальше» не справа внизу");
        }
        TeamSelectLayout.Result r = TeamSelectLayout.compute(960, 540, LH, 2 * LH, 22 * CH, 10 * CH, 5 * CH);
        int cardsH = r.cards()[0].h();
        assertTrue(cardsH >= 540 * 0.66, "карточки ниже ≈ 70 % высоты: " + cardsH);
    }
}
