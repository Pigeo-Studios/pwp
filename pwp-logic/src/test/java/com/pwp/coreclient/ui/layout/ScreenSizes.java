package com.pwp.coreclient.ui.layout;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Размеры экранов для тестов раскладок: окна 854×480 … 3840×2160 при GUI 2/3/4 — и в обычном масштабе Minecraft, и в
 * масштабе плотного экрана ({@link DenseScale}). Плюс проверки «внутри» и «не пересекаются».
 */
final class ScreenSizes {
    private ScreenSizes() {}

    static final int LH = 9;
    static final int CH = 6;

    static final int[][] WINDOWS = {
        {854, 480}, {1280, 720}, {1366, 768}, {1600, 900}, {1920, 1080}, {2560, 1440}, {3840, 2160}
    };

    record Size(String name, int w, int h) {}

    /** GUI scale как в Minecraft: не больше запрошенного и пока экран ≥ 320×240. */
    static int guiScale(int w, int h, int wanted) {
        int s = 1;
        while (s < wanted && w / (s + 1) >= 320 && h / (s + 1) >= 240) s++;
        return s;
    }

    /** Все размеры (без повторов): обычный GUI и плотный экран. */
    static List<Size> all() {
        Map<String, Size> out = new LinkedHashMap<>();
        for (int[] win : WINDOWS) {
            for (int gui = 2; gui <= 4; gui++) {
                int s = guiScale(win[0], win[1], gui);
                int dense = (int) DenseScale.target(s, win[0], win[1]);
                for (int k : new int[] {s, dense}) {
                    int w = (win[0] + k - 1) / k, h = (win[1] + k - 1) / k;
                    out.putIfAbsent(w + "x" + h, new Size(win[0] + "x" + win[1] + " GUI" + gui + " ×" + k, w, h));
                }
            }
        }
        return new ArrayList<>(out.values());
    }

    /** Поле экрана 1,5 %. */
    static Rect field(Size s) {
        int m = GridGuide.margin(s.w());
        return Rect.of(m, m, s.w() - 2 * m, s.h() - 2 * m);
    }

    static void inside(String name, Rect inner, Rect outer) {
        if (inner.w() == 0 || inner.h() == 0) return;
        assertTrue(
                inner.x() >= outer.x()
                        && inner.y() >= outer.y()
                        && inner.right() <= outer.right()
                        && inner.bottom() <= outer.bottom(),
                name + ": " + inner + " вне " + outer);
    }

    static void disjoint(String name, List<Rect> rects) {
        for (int i = 0; i < rects.size(); i++)
            for (int j = i + 1; j < rects.size(); j++)
                assertFalse(rects.get(i).intersects(rects.get(j)), name + ": " + rects.get(i) + " ↔ " + rects.get(j));
    }
}
