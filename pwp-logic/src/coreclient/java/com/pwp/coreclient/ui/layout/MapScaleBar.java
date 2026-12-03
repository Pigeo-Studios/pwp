package com.pwp.coreclient.ui.layout;

import java.util.ArrayList;
import java.util.List;

/**
 * Шкала масштаба карты как в Squad (SQUAD_MAP_DETAIL.md §3.1, кадр {@code H_0141_map_scale_bottom}): три линии подряд
 * с подписями, длины в отношении 1 : 3 : 9 («100m · 300m · 900m»), длина линии — метры при текущем масштабе. Основа
 * выбирается крупнейшей из {@link #BASES}, при которой самая длинная линия влезает в {@code maxPx}; если даже меньшая
 * основа не влезает целиком — длинные отрезки отбрасываются (останется один или два), но не рисуются за край.
 */
public final class MapScaleBar {
    private MapScaleBar() {}

    /** Основы шкалы, м (первый отрезок); второй и третий — ×3 и ×9. */
    public static final int[] BASES = {5, 10, 25, 50, 100, 200, 500, 1000};

    /** Отношение соседних отрезков (100 → 300 → 900). */
    public static final int RATIO = 3;

    /** Отрезков в шкале. */
    public static final int COUNT = 3;

    /** Отрезок: метры и длина в пикселях GUI. */
    public record Segment(int meters, int px) {}

    /**
     * Отрезки шкалы от короткого к длинному.
     *
     * @param bpp блоков (метров) на пиксель GUI, &gt; 0
     * @param maxPx предел длины линии, px
     * @param minPx короче этого отрезок не рисуется (неразличимая черта)
     */
    public static List<Segment> segments(double bpp, int maxPx, int minPx) {
        List<Segment> out = new ArrayList<>();
        if (!(bpp > 0) || maxPx <= 0) return out;
        int base = BASES[0];
        for (int b : BASES) {
            if (px(b * pow(COUNT - 1), bpp) <= maxPx) base = b;
        }
        int m = base;
        for (int i = 0; i < COUNT; i++, m *= RATIO) {
            int px = px(m, bpp);
            if (px > maxPx) break;
            if (px >= minPx) out.add(new Segment(m, px));
        }
        return out;
    }

    private static int pow(int n) {
        int r = 1;
        for (int i = 0; i < n; i++) r *= RATIO;
        return r;
    }

    private static int px(int meters, double bpp) {
        return (int) Math.round(meters / bpp);
    }

    /** Подпись: до 1000 м — «N м», дальше — километры с одной цифрой после точки, без «.0» («1.5», «2»). */
    public static String km(int meters) {
        if (meters % 1000 == 0) return Integer.toString(meters / 1000);
        return String.format(java.util.Locale.ROOT, "%.1f", meters / 1000.0);
    }

    /** Подпись в километрах (иначе в метрах). */
    public static boolean inKm(int meters) {
        return meters >= 1000;
    }
}
