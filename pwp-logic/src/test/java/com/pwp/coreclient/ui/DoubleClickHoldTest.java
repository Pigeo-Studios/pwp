package com.pwp.coreclient.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class DoubleClickHoldTest {
    @Test
    void secondClickOnSameIdInsideWindowIsDouble() {
        DoubleClick d = new DoubleClick();
        assertFalse(d.click("MAIN", 1000));
        assertTrue(d.click("MAIN", 1000 + DoubleClick.WINDOW_MS));
    }

    @Test
    void lateOrOtherIdIsNotDouble() {
        DoubleClick d = new DoubleClick();
        assertFalse(d.click("MAIN", 0));
        assertFalse(d.click("MAIN", DoubleClick.WINDOW_MS + 1));
        // другой id — новый первый клик
        assertFalse(d.click("RALLY", DoubleClick.WINDOW_MS + 50));
        assertTrue(d.click("RALLY", DoubleClick.WINDOW_MS + 100));
    }

    @Test
    void tripleClickIsOneDoubleThenFirst() {
        DoubleClick d = new DoubleClick();
        assertFalse(d.click("HUB:1:2:3", 0));
        assertTrue(d.click("HUB:1:2:3", 100));
        assertFalse(d.click("HUB:1:2:3", 200));
    }

    @Test
    void resetAndNullAndClockBackwards() {
        DoubleClick d = new DoubleClick();
        assertFalse(d.click("MAIN", 500));
        d.reset();
        assertFalse(d.click("MAIN", 600));
        assertFalse(d.click(null, 650));
        assertFalse(d.click(null, 660));
        assertFalse(d.click("MAIN", 1000));
        assertFalse(d.click("MAIN", 900)); // часы назад — не двойной
    }

    @Test
    void hoverDelayRestartsOnNewKeyAndFades() {
        HoverDelay h = new HoverDelay();
        assertEquals(0F, h.update("a", 0, 350));
        assertEquals(0F, h.update("a", 349, 350));
        assertEquals(0F, h.update("a", 350, 350));
        assertEquals(1F, h.update("a", 350 + HoverDelay.FADE_MS, 350));
        // другой объект — заново
        assertEquals(0F, h.update("b", 1000, 350));
        assertTrue(h.update("b", 1350 + HoverDelay.FADE_MS / 2, 350) > 0F);
        // ушёл с объектов — пусто, вернулся — снова с задержкой
        assertEquals(0F, h.update(null, 2000, 350));
        assertEquals(0F, h.update("b", 2001, 350));
        assertEquals(1F, h.update("b", 2001 + 350 + HoverDelay.FADE_MS, 350));
    }

    @Test
    void tapKeepsMenuHoldSelectsOrCloses() {
        assertEquals(HoldToSelect.Release.KEEP_OPEN, HoldToSelect.onRelease(0, true));
        assertEquals(HoldToSelect.Release.KEEP_OPEN, HoldToSelect.onRelease(HoldToSelect.TAP_MS - 1, true));
        assertEquals(HoldToSelect.Release.SELECT, HoldToSelect.onRelease(HoldToSelect.TAP_MS, true));
        assertEquals(HoldToSelect.Release.CLOSE, HoldToSelect.onRelease(2000, false));
        assertFalse(HoldToSelect.outsideRing(100, 100));
        assertFalse(HoldToSelect.outsideRing(150, 100));
        assertTrue(HoldToSelect.outsideRing(151, 100));
        assertFalse(HoldToSelect.outsideRing(1000, 0));
        assertTrue(HoldToSelect.closesOnRepress(true));
        assertFalse(HoldToSelect.closesOnRepress(false));
    }
}
