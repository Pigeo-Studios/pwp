package com.pigeostudios.pwp.warfare.director;

import java.util.List;

/**
 * Плавная линия через точки (центростремительный Catmull-Rom: без петель на острых углах) с отсчётом по длине — чтобы
 * камера и машины шли по ней с постоянной скоростью, а не «быстро на длинных отрезках, медленно на коротких». Дальше
 * концов линия продолжается прямой по касательной: колонна стоит до старта «за спиной» первой точки.
 */
public final class SplinePath {
    /** Отсчётов длины на отрезок между соседними точками. */
    private static final int STEPS = 48;

    private final double[][] points;
    /** Накопленная длина в отсчётах: {@code lengths[seg * STEPS + k]}. */
    private final double[] lengths;

    private final double total;

    /** @param points точки {x, y, z}; хотя бы одна */
    public SplinePath(List<double[]> points) {
        if (points.isEmpty()) throw new IllegalArgumentException("нет точек");
        this.points = points.toArray(new double[0][]);
        int segments = Math.max(0, this.points.length - 1);
        lengths = new double[segments * STEPS + 1];
        double sum = 0;
        double[] prev = segments == 0 ? this.points[0] : point(0, 0);
        for (int seg = 0; seg < segments; seg++) {
            for (int k = 1; k <= STEPS; k++) {
                double[] p = point(seg, (double) k / STEPS);
                sum += dist(prev, p);
                lengths[seg * STEPS + k] = sum;
                prev = p;
            }
        }
        total = sum;
    }

    public double length() {
        return total;
    }

    public int size() {
        return points.length;
    }

    /** Положение {параметр отрезка + доля} на длине {@code distance} (внутри линии), для интерполяции значений точек. */
    public double param(double distance) {
        if (points.length < 2 || total <= 0) return 0;
        double d = Math.max(0, Math.min(total, distance));
        int lo = 0;
        int hi = lengths.length - 1;
        while (hi - lo > 1) {
            int mid = (lo + hi) >>> 1;
            if (lengths[mid] <= d) lo = mid;
            else hi = mid;
        }
        double span = lengths[hi] - lengths[lo];
        double f = span <= 0 ? 0 : (d - lengths[lo]) / span;
        return (lo + f) / STEPS;
    }

    /** Точка на длине {@code distance}; меньше нуля или больше длины — продолжение прямой по касательной. */
    public double[] at(double distance) {
        if (points.length < 2 || total <= 0) return points[0].clone();
        if (distance < 0) return along(start(), tangent(0), distance);
        if (distance > total) return along(end(), tangent(total), distance - total);
        double u = param(distance);
        int seg = Math.min(points.length - 2, (int) Math.floor(u));
        return point(seg, u - seg);
    }

    /** Единичное направление движения на длине {@code distance} (концы — направление крайнего участка). */
    public double[] tangent(double distance) {
        if (points.length < 2 || total <= 0) return new double[] {0, 0, 1};
        double d = Math.max(0, Math.min(total, distance));
        double h = Math.min(0.5, total / 4);
        double a = Math.max(0, d - h);
        double b = Math.min(total, d + h);
        double[] p = inside(a);
        double[] q = inside(b);
        double dx = q[0] - p[0];
        double dy = q[1] - p[1];
        double dz = q[2] - p[2];
        double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
        return len < 1e-9 ? new double[] {0, 0, 1} : new double[] {dx / len, dy / len, dz / len};
    }

    /** Точка по параметру {@code u} = номер отрезка + доля (для значений, идущих «в ногу» с другой линией). */
    public double[] atParam(double u) {
        if (points.length < 2) return points[0].clone();
        double c = Math.max(0, Math.min(points.length - 1, u));
        int seg = Math.min(points.length - 2, (int) Math.floor(c));
        return point(seg, c - seg);
    }

    private double[] inside(double distance) {
        double u = param(distance);
        int seg = Math.min(points.length - 2, (int) Math.floor(u));
        return point(seg, u - seg);
    }

    private double[] start() {
        return points[0];
    }

    private double[] end() {
        return points[points.length - 1];
    }

    private static double[] along(double[] from, double[] dir, double by) {
        return new double[] {from[0] + dir[0] * by, from[1] + dir[1] * by, from[2] + dir[2] * by};
    }

    /** Точка отрезка {@code seg} (между точками seg и seg+1) на доле {@code t}. */
    private double[] point(int seg, double t) {
        double[] p1 = points[seg];
        double[] p2 = points[seg + 1];
        double[] p0 = seg > 0 ? points[seg - 1] : mirror(p2, p1);
        double[] p3 = seg + 2 < points.length ? points[seg + 2] : mirror(p1, p2);
        return catmullRom(p0, p1, p2, p3, t);
    }

    /** Отражение {@code a} относительно {@code center}: крайние отрезки без «загиба». */
    private static double[] mirror(double[] a, double[] center) {
        return new double[] {2 * center[0] - a[0], 2 * center[1] - a[1], 2 * center[2] - a[2]};
    }

    /** Центростремительный Catmull-Rom (alpha = 0.5), формула Barry–Goldman. */
    static double[] catmullRom(double[] p0, double[] p1, double[] p2, double[] p3, double t) {
        double t0 = 0;
        double t1 = t0 + knot(p0, p1);
        double t2 = t1 + knot(p1, p2);
        double t3 = t2 + knot(p2, p3);
        if (t2 - t1 < 1e-9) return p1.clone();
        double tt = t1 + (t2 - t1) * t;
        double[] out = new double[3];
        for (int i = 0; i < 3; i++) {
            double a1 = lerp(p0[i], p1[i], t0, t1, tt);
            double a2 = lerp(p1[i], p2[i], t1, t2, tt);
            double a3 = lerp(p2[i], p3[i], t2, t3, tt);
            double b1 = lerp(a1, a2, t0, t2, tt);
            double b2 = lerp(a2, a3, t1, t3, tt);
            out[i] = lerp(b1, b2, t1, t2, tt);
        }
        return out;
    }

    private static double knot(double[] a, double[] b) {
        return Math.max(1e-4, Math.sqrt(dist(a, b)));
    }

    private static double lerp(double a, double b, double ta, double tb, double t) {
        if (tb - ta < 1e-12) return a;
        return a + (b - a) * (t - ta) / (tb - ta);
    }

    static double dist(double[] a, double[] b) {
        double dx = a[0] - b[0];
        double dy = a[1] - b[1];
        double dz = a[2] - b[2];
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }
}
