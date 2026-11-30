package com.pigeostudios.pwp.warfare.match;

/**
 * Маршрут дрона разведки: строится один раз при вылете. Кольцо вокруг точки разведки — не идеальный круг (гуляет на пару
 * блоков вправо-влево и вверх-вниз); поверхность под ним сканируется, и над зданиями и горами маршрут плавно
 * поднимается ({@link CommanderRules#uavAltitude}). В полёте ничего не пересчитывается.
 */
public final class UavPath {

    /** Высота поверхности: первая свободная высота столбца. */
    @FunctionalInterface
    public interface Surface {
        int height(int x, int z);
    }

    /** Круг за столько тиков — по точке маршрута на тик. */
    public static final int TICKS = 400;

    /** Средний радиус, отклонение от него и наибольший «лишний» подъём волной (блоки). */
    public static final double RADIUS = 22, WOBBLE = 3, WAVE = 3;

    /** Набор и сброс высоты над преградой: блоков вверх на блок пути. */
    public static final double MAX_CLIMB = 0.35;

    /** Полуширина полосы поиска преград (размах крыла с запасом) и шаг сканирования по точкам маршрута. */
    private static final int HALF = 3, SCAN_EVERY = 5;

    /** Полуокно скругления подъёмов (точек). */
    private static final int SMOOTH = 20;

    private final double[] x = new double[TICKS], y = new double[TICKS], z = new double[TICKS];

    private UavPath() {}

    /** @param phaseA @param phaseB случайные фазы (радианы): у каждого вылета свой рисунок кольца */
    public static UavPath scan(double cx, double cz, double phaseA, double phaseB, Surface surface) {
        UavPath p = new UavPath();
        for (int i = 0; i < TICKS; i++) {
            double a = 2 * Math.PI * i / TICKS;
            double r = RADIUS + WOBBLE * (2 * Math.sin(2 * a + phaseA) + Math.sin(5 * a + phaseB)) / 3;
            p.x[i] = cx + Math.cos(a) * r;
            p.z[i] = cz + Math.sin(a) * r;
        }
        int ground = surface.height((int) Math.floor(cx), (int) Math.floor(cz));
        double[] need = new double[TICKS];
        for (int i = 0; i < TICKS; i += SCAN_EVERY) {
            int bx = (int) Math.floor(p.x[i]), bz = (int) Math.floor(p.z[i]);
            int top = Integer.MIN_VALUE;
            for (int dx = -HALF; dx <= HALF; dx++) {
                for (int dz = -HALF; dz <= HALF; dz++) top = Math.max(top, surface.height(bx + dx, bz + dz));
            }
            double h = CommanderRules.uavAltitude(ground, top);
            for (int j = i; j < i + SCAN_EVERY && j < TICKS; j++) need[j] = h;
        }
        double[] high = smooth(p, need);
        for (int i = 0; i < TICKS; i++) {
            double a = 2 * Math.PI * i / TICKS;
            double wave = WAVE * (1 + Math.sin(3 * a + phaseB)) / 2; // только вверх: ниже нужного не опускаемся
            p.y[i] = Math.min(high[i] + wave, CommanderRules.UAV_CEILING);
        }
        return p;
    }

    /** Плавный профиль не ниже нужного: расширить вершины, ограничить уклон, скруглить средним. */
    private static double[] smooth(UavPath p, double[] need) {
        double[] h = new double[TICKS];
        for (int i = 0; i < TICKS; i++) {
            for (int d = -SMOOTH; d <= SMOOTH; d++) h[i] = Math.max(h[i], need[Math.floorMod(i + d, TICKS)]);
        }
        // два круга в каждую сторону — подъём «переходит» через начало кольца
        for (int k = 1; k < 2 * TICKS; k++) {
            int i = k % TICKS, prev = (k - 1) % TICKS;
            h[i] = Math.max(h[i], h[prev] - MAX_CLIMB * p.step(prev, i));
        }
        for (int k = 2 * TICKS - 2; k >= 0; k--) {
            int i = k % TICKS, next = (k + 1) % TICKS;
            h[i] = Math.max(h[i], h[next] - MAX_CLIMB * p.step(i, next));
        }
        double[] out = new double[TICKS];
        for (int i = 0; i < TICKS; i++) {
            double sum = 0;
            for (int d = -SMOOTH; d <= SMOOTH; d++) sum += h[Math.floorMod(i + d, TICKS)];
            out[i] = sum / (2 * SMOOTH + 1);
        }
        return out;
    }

    private double step(int from, int to) {
        return Math.hypot(x[to] - x[from], z[to] - z[from]);
    }

    public double x(int tick) {
        return x[Math.floorMod(tick, TICKS)];
    }

    public double y(int tick) {
        return y[Math.floorMod(tick, TICKS)];
    }

    public double z(int tick) {
        return z[Math.floorMod(tick, TICKS)];
    }

    /** Курс носа по касательной к маршруту (углы Minecraft: 0 — на +Z). */
    public float yaw(int tick) {
        return (float) Math.toDegrees(Math.atan2(z(tick + 1) - z(tick), x(tick + 1) - x(tick))) - 90F;
    }

    /** Тангаж по подъёму маршрута (углы Minecraft: минус — нос вверх). */
    public float pitch(int tick) {
        double flat = Math.hypot(x(tick + 1) - x(tick), z(tick + 1) - z(tick));
        return (float) -Math.toDegrees(Math.atan2(y(tick + 1) - y(tick), flat));
    }
}
