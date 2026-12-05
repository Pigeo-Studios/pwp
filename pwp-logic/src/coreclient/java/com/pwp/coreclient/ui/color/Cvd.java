package com.pwp.coreclient.ui.color;

/**
 * Симуляция дальтонизма и различимость цветов — чистая математика без Minecraft.
 *
 * <p>Симуляция — матрицы Machado, Oliveira, Fernandes (2009) при полной тяжести, в линейном sRGB (как в DaltonLens и
 * в {@code tools/colorblind_sim.py} — числа те же). Различимость — ΔE CIE76 в CIELAB (D65): ≈2 — порог заметности,
 * ≥20 — цвета не спутать на маленьком значке.
 */
public final class Cvd {
    private Cvd() {}

    /** Тип нарушения: нет L- (протан), M- (дейтан) или S-колбочек (тритан). */
    public enum Kind {
        NONE,
        PROTAN,
        DEUTAN,
        TRITAN
    }

    private static final double[][] PROTAN = {
        {0.152286, 1.052583, -0.204868},
        {0.114503, 0.786281, 0.099216},
        {-0.003882, -0.048116, 1.051998}
    };
    private static final double[][] DEUTAN = {
        {0.367322, 0.860646, -0.227968},
        {0.280085, 0.672501, 0.047413},
        {-0.011820, 0.042940, 0.968881}
    };
    private static final double[][] TRITAN = {
        {1.255528, -0.076749, -0.178779},
        {-0.078411, 0.930809, 0.147602},
        {0.004733, 0.691367, 0.303900}
    };

    /** Как цвет {@code rgb} (0xRRGGBB, альфа сохраняется) видит человек с нарушением {@code kind}. */
    public static int simulate(int rgb, Kind kind) {
        if (kind == Kind.NONE) return rgb;
        double[][] m =
                switch (kind) {
                    case PROTAN -> PROTAN;
                    case DEUTAN -> DEUTAN;
                    default -> TRITAN;
                };
        double r = lin((rgb >> 16) & 0xFF), g = lin((rgb >> 8) & 0xFF), b = lin(rgb & 0xFF);
        int or = unlin(m[0][0] * r + m[0][1] * g + m[0][2] * b);
        int og = unlin(m[1][0] * r + m[1][1] * g + m[1][2] * b);
        int ob = unlin(m[2][0] * r + m[2][1] * g + m[2][2] * b);
        return (rgb & 0xFF000000) | (or << 16) | (og << 8) | ob;
    }

    /** ΔE CIE76 между двумя цветами (альфа не учитывается). */
    public static double deltaE(int a, int b) {
        double[] la = lab(a), lb = lab(b);
        double dl = la[0] - lb[0], da = la[1] - lb[1], db = la[2] - lb[2];
        return Math.sqrt(dl * dl + da * da + db * db);
    }

    /** ΔE после симуляции обоих цветов. */
    public static double deltaE(int a, int b, Kind kind) {
        return deltaE(simulate(a, kind), simulate(b, kind));
    }

    /** Контраст WCAG 2.x (1..21): текст ≥ 4.5 к фону читается. */
    public static double contrast(int a, int b) {
        double la = luminance(a), lb = luminance(b);
        return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
    }

    /** Относительная яркость WCAG (0..1). */
    public static double luminance(int rgb) {
        return 0.2126 * lin((rgb >> 16) & 0xFF) + 0.7152 * lin((rgb >> 8) & 0xFF) + 0.0722 * lin(rgb & 0xFF);
    }

    /** Смесь цветов (t=0 — a, t=1 — b), альфа берётся у a. */
    public static int mix(int a, int b, double t) {
        int r = (int) Math.round(((a >> 16) & 0xFF) + (((b >> 16) & 0xFF) - ((a >> 16) & 0xFF)) * t);
        int g = (int) Math.round(((a >> 8) & 0xFF) + (((b >> 8) & 0xFF) - ((a >> 8) & 0xFF)) * t);
        int bl = (int) Math.round((a & 0xFF) + ((b & 0xFF) - (a & 0xFF)) * t);
        return (a & 0xFF000000) | (clamp(r) << 16) | (clamp(g) << 8) | clamp(bl);
    }

    private static double[] lab(int rgb) {
        double r = lin((rgb >> 16) & 0xFF), g = lin((rgb >> 8) & 0xFF), b = lin(rgb & 0xFF);
        double x = (0.4124 * r + 0.3576 * g + 0.1805 * b) / 0.95047;
        double y = 0.2126 * r + 0.7152 * g + 0.0722 * b;
        double z = (0.0193 * r + 0.1192 * g + 0.9505 * b) / 1.08883;
        double fx = f(x), fy = f(y), fz = f(z);
        return new double[] {116 * fy - 16, 500 * (fx - fy), 200 * (fy - fz)};
    }

    private static double f(double t) {
        return t > 0.008856 ? Math.cbrt(t) : 7.787 * t + 16.0 / 116.0;
    }

    private static double lin(int c) {
        double v = c / 255.0;
        return v <= 0.04045 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4);
    }

    private static int unlin(double v) {
        v = Math.max(0, Math.min(1, v));
        double s = v <= 0.0031308 ? 12.92 * v : 1.055 * Math.pow(v, 1 / 2.4) - 0.055;
        return clamp((int) Math.round(s * 255));
    }

    private static int clamp(int v) {
        return Math.max(0, Math.min(255, v));
    }
}
