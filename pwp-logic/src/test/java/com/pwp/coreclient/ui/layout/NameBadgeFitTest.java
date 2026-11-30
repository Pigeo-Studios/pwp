package com.pwp.coreclient.ui.layout;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class NameBadgeFitTest {
    // моноширинно 6 px на символ, как шрифт Minecraft в среднем
    private static int w(int chars) {
        return chars * 6;
    }

    @Test
    void noBadgeNameTakesColumn() {
        var f = NameBadgeFit.fit(108, w(18), 0, 30, 4);
        assertFalse(f.secondLine());
        assertEquals(108, f.nameMax());
        assertEquals(0, f.badgeMax());
    }

    @Test
    void everythingFitsInline() {
        var f = NameBadgeFit.fit(150, w(8), 50, 39, 4);
        assertFalse(f.secondLine());
        assertEquals(w(8), f.nameMax());
        assertEquals(150 - w(8) - 4, f.badgeMax());
    }

    @Test
    void shortTitleRoomStaysInlineWithEllipsis() {
        // ник 12 символов, значки 80, минимум 39: 72 + 4 + 39 = 115 ≤ 120
        var f = NameBadgeFit.fit(120, w(12), 80, 39, 4);
        assertFalse(f.secondLine());
        assertEquals(120 - w(12) - 4, f.badgeMax());
    }

    @Test
    void longNickMovesTitleToSecondLineNickWhole() {
        // GUI 4: колонка ~108 px, ник 16 символов (+ «★ ») — титул второй строкой, ник не режется
        int nick = w(18);
        var f = NameBadgeFit.fit(108, nick, 60, 39, 4);
        assertTrue(f.secondLine());
        assertTrue(f.nameMax() >= nick, "ник целиком");
        assertEquals(108, f.badgeMax());
    }

    @Test
    void nickWiderThanColumnStillCut() {
        var f = NameBadgeFit.fit(80, w(18), 60, 39, 4);
        assertTrue(f.secondLine());
        assertEquals(80, f.nameMax());
    }

    @Test
    void patchOnlyNeedsItsWidth() {
        // только нашивка (9 px): минимум больше значков — нужна лишь её ширина
        var f = NameBadgeFit.fit(110, w(16), 9, 39, 4);
        assertFalse(f.secondLine());
    }
}
