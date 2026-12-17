package com.pwp.api.cosmetics;

import java.util.UUID;

/**
 * Пейнтбол в лобби — правила без Minecraft ({@code docs/SUPPORT.md}): полёт шарика, темп стрельбы, сколько живут кляксы и
 * куда клякса ложится на модели игрока. Урона и отбрасывания нет, кляксы только рисует клиент (мир не меняется).
 *
 * <p>Как сделано у других: краска на игроке в Splatcraft — маска по UV скина, кровь в BleedFX — декали на гранях блоков,
 * гаснут через 60 с. Здесь клякса на игроке — наклейка на грань части модели (голова, корпус, руки, ноги): идёт за
 * анимацией, не зависит от скина; на блоках — наклейка на грань, которая может перейти на соседний блок той же
 * плоскости, но не свисает в воздух.
 *
 * <p>Координаты модели — пиксели модели игрока ({@code PlayerModel}): y вниз, перед — −z, правая рука игрока — −x.
 */
public final class Paintball {
    /** Скорость вылета, блоки/тик (≈ 50 м/с: шарик видно в полёте). */
    public static final double SPEED = 2.5;

    public static final double GRAVITY = 0.03;
    public static final double DRAG = 0.99;
    /** Сколько тиков шарик летит (≈ 80 блоков), потом пропадает. */
    public static final int MAX_TICKS = 40;
    /**
     * Темп: выстрел раз в 4 тика (5 в секунду) — так игра сама повторяет ПКМ, пока кнопка зажата. Сервер ждёт на тик
     * меньше: пакеты по сети приходят неровно, и строгие 4 тика съедали бы каждый второй выстрел.
     */
    public static final int COOLDOWN_TICKS = 3;
    /** Хлопушка (конфетти): раз в 10 с, хлопает через 12 тиков полёта или о цель. */
    public static final int CONFETTI_COOLDOWN_TICKS = 200;

    public static final int CONFETTI_TICKS = 12;
    /** Вид выстрела: краска или конфетти. */
    public static final byte PAINT = 0;

    public static final byte CONFETTI = 1;
    /** Кому рассылать выстрелы и попадания, блоки. */
    public static final double SEND_RANGE = 96;

    public static final long BLOCK_LIFE_MS = 60_000L;
    public static final long BODY_LIFE_MS = 45_000L;
    /** Последние мс жизни клякса бледнеет. */
    public static final long FADE_MS = 6_000L;
    /** Клякс на блоках у клиента (старые уходят первыми). */
    public static final int MAX_BLOCK = 400;
    /** Клякс на одном игроке. */
    public static final int MAX_BODY = 24;
    /** Клякса «на экране» у того, в кого попали. */
    public static final long SCREEN_MS = 2_500L;

    /** Размер кляксы: на блоке — доля грани, на модели — пиксели модели. */
    public static final double BLOCK_SIZE = 0.8;

    public static final double BODY_SIZE = 6;
    /** Сколько рисунков клякс на листе (последняя клетка листа — шарик). */
    public static final int VARIANTS = 3;

    /** Яркие цвета краски (RGB); цвет игрока — по uuid, у каждого свой и всегда один. */
    public static final int[] COLORS = {
        0xE53935, 0xFB8C00, 0xFDD835, 0x7CB342, 0x00ACC1, 0x1E88E5, 0x8E24AA, 0xEC407A, 0xC6FF00, 0x26A69A
    };

    private Paintball() {}

    /** Можно ли стрелять этим ({@link #PAINT} — маркер, «Ветеран» и выше; {@link #CONFETTI} — хлопушка, любая ступень). */
    public static boolean allowed(byte kind, int tier) {
        return kind == CONFETTI ? SupportPerks.confetti(tier) : SupportPerks.paintball(tier);
    }

    public static int maxTicks(byte kind) {
        return kind == CONFETTI ? CONFETTI_TICKS : MAX_TICKS;
    }

    public static int cooldown(byte kind) {
        return kind == CONFETTI ? CONFETTI_COOLDOWN_TICKS : COOLDOWN_TICKS;
    }

    public static int color(UUID player) {
        return player == null ? COLORS[0] : COLORS[Math.floorMod(player.hashCode(), COLORS.length)];
    }

    /** Один тик полёта: сдвиг, сопротивление, тяжесть ({@code pos}, {@code vel} — x, y, z; меняются на месте). */
    public static void step(double[] pos, double[] vel) {
        for (int i = 0; i < 3; i++) pos[i] += vel[i];
        for (int i = 0; i < 3; i++) vel[i] *= DRAG;
        vel[1] -= GRAVITY;
    }

    /** Прозрачность кляксы: 1 — свежая, к концу жизни бледнеет; меньше 0 — пора убрать. */
    public static float alpha(long born, long life, long now) {
        long left = born + life - now;
        if (left <= 0) return -1F;
        return left >= FADE_MS ? 1F : (float) left / FADE_MS;
    }

    // ── клякса на блоке ──

    /**
     * Центр кляксы на грани блока ({@code u}, {@code v} — 0..1 по грани): к краю, за которым продолжается та же
     * плоскость ({@code overhang}: −u, +u, −v, +v), клякса может заходить, к остальным — прижимается внутрь.
     */
    public static double[] clampOnFace(double u, double v, double size, boolean[] overhang) {
        double h = size / 2;
        double cu = u, cv = v;
        if (!overhang[0]) cu = Math.max(cu, h);
        if (!overhang[1]) cu = Math.min(cu, 1 - h);
        if (!overhang[2]) cv = Math.max(cv, h);
        if (!overhang[3]) cv = Math.min(cv, 1 - h);
        if (!overhang[0] && !overhang[1] && size > 1) cu = 0.5;
        if (!overhang[2] && !overhang[3] && size > 1) cv = 0.5;
        return new double[] {cu, cv};
    }

    // ── клякса на игроке ──

    /** Часть модели: точка поворота и коробка (пиксели модели, как в {@code PlayerModel}). */
    public enum Part {
        HEAD(0, 0, 0, -4, -8, -4, 8, 8, 8),
        BODY(0, 0, 0, -4, 0, -2, 8, 12, 4),
        RIGHT_ARM(-5, 2, 0, -3, -2, -2, 4, 12, 4),
        LEFT_ARM(5, 2, 0, -1, -2, -2, 4, 12, 4),
        RIGHT_LEG(-1.9, 12, 0, -2, 0, -2, 4, 12, 4),
        LEFT_LEG(1.9, 12, 0, -2, 0, -2, 4, 12, 4);

        final double[] pivot;
        final double[] min;
        final double[] size;

        Part(double px, double py, double pz, double x, double y, double z, double w, double h, double d) {
            pivot = new double[] {px, py, pz};
            min = new double[] {x, y, z};
            size = new double[] {w, h, d};
        }

        /** Коробка части в своих координатах (с поправкой на тонкие руки «Alex»). */
        double[] min(boolean slim) {
            if (slim && this == RIGHT_ARM) return new double[] {-2, -2, -2};
            return min;
        }

        double[] size(boolean slim) {
            if (slim && (this == RIGHT_ARM || this == LEFT_ARM)) return new double[] {3, 12, 4};
            return size;
        }

        double[] pivot(boolean slim) {
            if (slim && (this == RIGHT_ARM || this == LEFT_ARM)) return new double[] {pivot[0], 2.5, pivot[2]};
            return pivot;
        }
    }

    /**
     * Клякса на части модели: грань — ось {@code axis} (0 — x, 1 — y, 2 — z) и сторона {@code sign} (±1), {@code plane} —
     * координата грани, {@code u}/{@code v} — центр по двум другим осям (по порядку), {@code size} — размер; всё в
     * координатах части (пиксели от её точки поворота), как вершины её коробки.
     */
    public record BodySplat(Part part, int axis, int sign, double plane, double u, double v, double size) {}

    /**
     * Точка попадания в пиксели модели: {@code rx, ry, rz} — от ног игрока (блоки, мир), {@code bodyYaw} — поворот
     * корпуса (градусы, как {@code yBodyRot}). Обратное к повороту модели при рисовке: поворот на {@code 180 − yaw},
     * отражение x и y, подъём на 1.501.
     */
    public static double[] toModel(double rx, double ry, double rz, float bodyYaw) {
        double[] v = rotY(rx, ry, rz, bodyYaw - 180F);
        return new double[] {-16 * v[0], 16 * (1.501 - v[1]), 16 * v[2]};
    }

    /** Направление полёта в осях модели (без сдвига). */
    public static double[] dirToModel(double dx, double dy, double dz, float bodyYaw) {
        double[] v = rotY(dx, dy, dz, bodyYaw - 180F);
        return new double[] {-v[0], -v[1], v[2]};
    }

    /** Поворот вокруг вертикали как {@code Axis.YP.rotationDegrees}. */
    static double[] rotY(double x, double y, double z, double deg) {
        double a = Math.toRadians(deg), c = Math.cos(a), s = Math.sin(a);
        return new double[] {x * c + z * s, y, -x * s + z * c};
    }

    /**
     * Куда на модели легла клякса: ближайшая к точке часть, её грань, обращённая к стрелку (против направления полёта),
     * ближайшая к точке; центр — проекция точки, прижатая так, чтобы клякса не вылезала за грань.
     */
    public static BodySplat onBody(double[] model, double[] dir, boolean slim, double size) {
        Part best = Part.BODY;
        double bestDist = Double.MAX_VALUE;
        for (Part p : Part.values()) {
            double d = boxDistance(model, p, slim);
            if (d < bestDist - 1e-9) {
                bestDist = d;
                best = p;
            }
        }
        double[] piv = best.pivot(slim), mn = best.min(slim), sz = best.size(slim);
        double[] local = {model[0] - piv[0], model[1] - piv[1], model[2] - piv[2]};
        int faceAxis = 2, faceSign = -1;
        double faceGap = Double.MAX_VALUE;
        boolean anyFacing = Math.abs(dir[0]) + Math.abs(dir[1]) + Math.abs(dir[2]) > 1e-9;
        for (int axis = 0; axis < 3; axis++) {
            for (int sign = -1; sign <= 1; sign += 2) {
                if (anyFacing && sign * dir[axis] >= 0) continue; // грань смотрит от стрелка
                double plane = sign < 0 ? mn[axis] : mn[axis] + sz[axis];
                double gap = Math.abs(local[axis] - plane);
                if (gap < faceGap) {
                    faceGap = gap;
                    faceAxis = axis;
                    faceSign = sign;
                }
            }
        }
        int ua = faceAxis == 0 ? 1 : 0, va = faceAxis == 2 ? 1 : 2;
        double s = Math.min(size, Math.min(sz[ua], sz[va]));
        double u = clamp(local[ua], mn[ua] + s / 2, mn[ua] + sz[ua] - s / 2);
        double v = clamp(local[va], mn[va] + s / 2, mn[va] + sz[va] - s / 2);
        double plane = faceSign < 0 ? mn[faceAxis] : mn[faceAxis] + sz[faceAxis];
        return new BodySplat(best, faceAxis, faceSign, plane, u, v, s);
    }

    /** Расстояние от точки (пиксели модели) до коробки части (0 — внутри). */
    static double boxDistance(double[] m, Part p, boolean slim) {
        double[] piv = p.pivot(slim), mn = p.min(slim), sz = p.size(slim);
        double sum = 0;
        for (int i = 0; i < 3; i++) {
            double lo = piv[i] + mn[i], hi = lo + sz[i];
            double d = m[i] < lo ? lo - m[i] : (m[i] > hi ? m[i] - hi : 0);
            sum += d * d;
        }
        return Math.sqrt(sum);
    }

    private static double clamp(double x, double lo, double hi) {
        return lo > hi ? (lo + hi) / 2 : Math.max(lo, Math.min(hi, x));
    }
}
