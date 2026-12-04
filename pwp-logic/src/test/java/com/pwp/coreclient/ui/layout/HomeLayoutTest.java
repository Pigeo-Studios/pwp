package com.pwp.coreclient.ui.layout;

import static com.pwp.coreclient.ui.layout.ScreenSizes.CH;
import static com.pwp.coreclient.ui.layout.ScreenSizes.LH;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pwp.coreclient.lobby.HomeLayout;
import com.pwp.coreclient.lobby.HomeSideLayout;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * «Главная» лобби «как Squad» ({@link HomeLayout}): на всех окнах и GUI 2/3/4, со списком матчей и без — части внутри
 * вкладки и не пересекаются; правая колонка ({@link HomeSideLayout}) не заходит на главную строку.
 */
class HomeLayoutTest {
    /** Область вкладки: экран без шапки лобби (≈ 40) и подвала (≈ 20). */
    private static Rect tabArea(ScreenSizes.Size s) {
        int m = GridGuide.margin(s.w());
        return Rect.of(m, 40, s.w() - 2 * m, Math.max(0, s.h() - 40 - 20));
    }

    @Test
    void allSizes() {
        int hubW = 12 * CH + 24; // «Меню PWP» + значок + поля
        for (ScreenSizes.Size s : ScreenSizes.all()) {
            Rect area = tabArea(s);
            for (boolean others : new boolean[] {false, true}) {
                HomeLayout.Result r = HomeLayout.compute(area, LH, 20, others, hubW);
                String n = s.name() + (others ? " +матчи" : "");
                List<Rect> parts = new ArrayList<>(List.of(r.hero(), r.main()));
                if (r.list().h() > 0) parts.add(r.list());
                if (r.side().w() > 0) parts.add(r.hub());
                for (Rect x : parts) ScreenSizes.inside(n, x, area);
                ScreenSizes.disjoint(n, parts);
                ScreenSizes.inside(n, r.bar(), r.hero());
                ScreenSizes.inside(n, r.caption(), r.hero());
                assertTrue(!r.bar().intersects(r.caption()), n + ": полоса на подписи");
                assertTrue(r.heroBottom() <= r.bar().y(), n + ": подробности на полосе");
                assertTrue(r.main().w() >= Math.min(HomeLayout.MAIN_MIN_W, area.w()), n + ": главная кнопка узкая");
                if (r.side().w() > 0) {
                    ScreenSizes.inside(n, r.main(), r.side());
                    ScreenSizes.inside(n, r.hub(), r.side());
                    assertTrue(!r.side().intersects(r.hero()), n + ": колонка на «Сейчас»");
                    // профиль, задания и лидеры — над главной строкой
                    HomeSideLayout.Parts p =
                            HomeSideLayout.split(r.stackH(), 6, HomeLayout.mainRowH(r), 86, 40, 70, 40, 44);
                    assertTrue(
                            r.side().y() + p.contentBottom()
                                    <= Math.min(r.main().y(), r.hub().y()) - 6,
                            n + ": карточки колонки на главной кнопке");
                } else {
                    // одна колонка: подпись полосы — слева от кнопки, полоса — над ней
                    assertTrue(!r.caption().intersects(r.main()), n + ": подпись на кнопке");
                    assertTrue(r.bar().bottom() <= r.main().y(), n + ": полоса на кнопке");
                }
            }
        }
    }

    @Test
    void wideLikeSquad() {
        // 1600×900 при GUI 2: «Сейчас» слева ≈ 42 %, колонка справа ≈ 30 %, середина свободна
        Rect area = Rect.of(12, 40, 776, 390);
        HomeLayout.Result r = HomeLayout.compute(area, LH, 20, false, 96);
        assertTrue(r.wide());
        assertEquals(Math.round(776 * HomeLayout.WIDE_LEFT), r.hero().w(), 1);
        assertEquals(area.right(), r.side().right());
        assertTrue(r.side().x() - r.hero().right() >= 776 * 0.2, "середина под фон уже 20 %");
        assertEquals(HomeLayout.TALL_MAIN_H, r.main().h(), "высокая главная кнопка, как «FIND MATCH»");
        assertEquals(r.side().bottom(), r.main().bottom());
        assertTrue(r.hub().x() > r.main().x(), "меню — справа от главной, как «⋮»");
    }
}
