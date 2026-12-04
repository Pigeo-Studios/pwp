package com.pwp.coreclient.ui.layout;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Меню меток (G_1153): ряд на точке клика, список над значком, всё на экране и без наложений на 854×480…4K. */
class MarkerMenuLayoutTest {
    private static final int[][] WINDOWS = {
        {854, 480}, {1280, 720}, {1366, 768}, {1920, 1080}, {2560, 1440}, {3840, 2160}
    };

    @Test
    void rowCentersOnClick() {
        MarkerMenuLayout.Row r = MarkerMenuLayout.row(960, 540, 480, 270, 2, 5);
        Rect c = r.tile(r.center());
        assertEquals(480, c.centerX(), 1);
        assertEquals(270, c.centerY(), 1);
        // значки слева направо без наложений, шаг одинаковый
        for (int i = 1; i < r.tiles().length; i++) {
            assertFalse(r.tile(i - 1).intersects(r.tile(i)));
            assertEquals(
                    r.tile(i).x() - r.tile(i - 1).x(), r.tile(1).x() - r.tile(0).x());
        }
        assertEquals(24, MarkerMenuLayout.tile(540));
    }

    @Test
    void listAboveAnchorLeftAligned() {
        MarkerMenuLayout.Row r = MarkerMenuLayout.row(960, 540, 480, 270, 2, 5);
        Rect l = MarkerMenuLayout.popup(r, 1, 130, 6 * 16, 960, 540);
        assertEquals(r.tile(1).x(), l.x());
        assertTrue(l.bottom() <= r.row().y());
    }

    @Test
    void everyClickEverywhereStaysOnScreen() {
        for (int[] win : WINDOWS)
            for (int gui = 2; gui <= 4; gui++) {
                int w = win[0] / gui, h = win[1] / gui;
                if (w < 320 || h < 240) continue;
                String at = win[0] + "×" + win[1] + " GUI " + gui;
                int listRows = 7;
                int[][] clicks = {{0, 0}, {w, 0}, {0, h}, {w, h}, {w / 2, h / 2}, {w / 2, 0}, {w / 2, h}};
                for (int[] c : clicks) {
                    MarkerMenuLayout.Row r = MarkerMenuLayout.row(w, h, c[0], c[1], 4, 5);
                    assertTrue(
                            r.row().x() >= MarkerMenuLayout.EDGE && r.row().right() <= w - MarkerMenuLayout.EDGE, at);
                    assertTrue(
                            r.row().y() >= MarkerMenuLayout.EDGE && r.row().bottom() <= h - MarkerMenuLayout.EDGE, at);
                    int rowH = MarkerMenuLayout.listRow(h);
                    int rows = Math.min(listRows, MarkerMenuLayout.maxRows(r, h));
                    assertTrue(rows >= 5, at + " в список влезает только " + rows + " строк");
                    for (int anchor = 0; anchor < r.tiles().length; anchor++) {
                        Rect l = MarkerMenuLayout.popup(r, anchor, 150, rows * rowH, w, h);
                        assertTrue(l.x() >= MarkerMenuLayout.EDGE && l.right() <= w - MarkerMenuLayout.EDGE, at);
                        assertTrue(l.y() >= MarkerMenuLayout.EDGE && l.bottom() <= h - MarkerMenuLayout.EDGE, at);
                        assertFalse(
                                l.intersects(r.row()),
                                at + " список лёг на ряд значков (клик " + c[0] + "," + c[1] + ")");
                    }
                }
            }
    }
}
