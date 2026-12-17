package com.pigeostudios.pwp.warfare.duel;

import com.pigeostudios.pwp.warfare.training.LobbyRange.Material;

/**
 * Дизайн дуэльной комнатки (просьба владельца 13.12: «комнатки не однотипные, как на UKN»): материалы пола, стен и
 * укрытий и их раскладка (или процедурная — {@link #GENERATED}). Поле у всех одно (27×27 внутри стен, {@code LobbyRange.DUEL_HALF}), места появления — у
 * торцов. Укрытия задаются от центра {dx0, dz0, dx1, dz1, высота} и ставятся ещё и в точку, симметричную центру
 * (поворот на 180°): у обеих сторон всё одинаково — честно. Какой дизайн у какой комнаты — настройка админа
 * (настройки комнаты, {@link DuelRules.Settings}); раскладку блоков строит {@code LobbyRange}.
 */
public enum DuelDesign {
    /** Склад: ящики и столбы, светлый пол. */
    WAREHOUSE("warehouse", Material.ARENA_FLOOR, Material.ARENA_WALL, Material.COVER, new int[][] {
        {-2, 0, 2, 0, 2}, {-8, -5, -6, -4, 2}, {5, -7, 6, -6, 3}, {-11, -1, -10, 1, 2}
    }),
    /** Руины: обломки стен, столб посередине, мох. */
    RUINS("ruins", Material.ARENA_FLOOR_MOSS, Material.ARENA_WALL_RUIN, Material.COVER_STONE, new int[][] {
        {-1, -1, 1, 1, 3}, {-9, -4, -5, -4, 3}, {4, -9, 4, -6, 2}, {-12, -9, -10, -9, 2}, {8, -1, 9, 0, 2}
    }),
    /** Коридоры: две длинные стены делят поле на проходы. */
    CORRIDORS(
            "corridors", Material.ARENA_FLOOR_DARK, Material.ARENA_WALL_CONCRETE, Material.COVER_CONCRETE, new int[][] {
                {-6, -10, -6, 2, 3}, {-1, -5, 1, -5, 2}, {-12, -4, -9, -4, 2}, {2, -1, 3, 0, 2}
            }),
    /** Пустыня: открытое поле, низкие укрытия — бой на дальности. */
    DESERT("desert", Material.ARENA_FLOOR_SAND, Material.ARENA_WALL_SAND, Material.COVER_SAND, new int[][] {
        {-2, 0, 2, 0, 2}, {-10, -6, -9, -5, 2}, {5, -3, 6, -2, 2}, {-4, -9, -3, -9, 1}
    }),
    /** Контейнеры: высокие блоки, ближний бой из-за углов. */
    CONTAINERS("containers", Material.ARENA_FLOOR_DARK, Material.ARENA_WALL, Material.COVER_CONTAINER, new int[][] {
        {-3, -1, 3, 0, 2}, {-10, -8, -6, -7, 3}, {2, -9, 3, -5, 3}, {8, -2, 11, -1, 3}
    }),
    /**
     * Случайная: укрытия процедурно по зерну комнаты (хозяин жмёт «Другая планировка» — новое зерно), материалы — одного
     * из дизайнов выше по тому же зерну. Честность та же: зеркально, места появления свободны, с места на место не
     * простреливается.
     */
    GENERATED("generated", Material.ARENA_FLOOR, Material.ARENA_WALL, Material.COVER, new int[0][]);

    public final String id;
    public final Material floor;
    public final Material wall;
    public final Material cover;
    private final int[][] boxes;

    DuelDesign(String id, Material floor, Material wall, Material cover, int[][] boxes) {
        this.id = id;
        this.floor = floor;
        this.wall = wall;
        this.cover = cover;
        this.boxes = boxes;
    }

    /** Дизайн, чьи материалы у арены: у «Случайной» — один из готовых по зерну, у остальных — он сам. */
    public DuelDesign theme(long seed) {
        if (this != GENERATED) return this;
        return values()[(int) Math.floorMod(seed, (long) values().length - 1)];
    }

    /** Укрытия: заданные (или сгенерированные по зерну) и симметричные им, {dx0, dz0, dx1, dz1, высота}. */
    public int[][] covers(long seed) {
        int[][] half = this == GENERATED ? generate(seed) : boxes;
        int[][] out = new int[half.length * 2][];
        for (int i = 0; i < half.length; i++) {
            int[] c = half[i];
            out[2 * i] = c.clone();
            out[2 * i + 1] = new int[] {-c[2], -c[3], -c[0], -c[1], c[4]};
        }
        return out;
    }

    /** Высота укрытия в клетке (dx, dz) от центра; 0 — пусто. Для превью сверху. */
    public int coverHeight(int dx, int dz, long seed) {
        int h = 0;
        for (int[] c : covers(seed)) if (dx >= c[0] && dx <= c[2] && dz >= c[1] && dz <= c[3]) h = Math.max(h, c[4]);
        return h;
    }

    /** Ближе к стене укрытие не ставится (проход вдоль стен). */
    static final int GEN_EDGE = 12;

    /**
     * Половина укрытий «Случайной» (вторую даёт зеркало): поперёк оси — стенка выше глаз (с места на место не
     * простреливается), дальше 3–5 ящиков, столбов и стенок в своей половине (dz &lt; 0), мимо места появления.
     */
    static int[][] generate(long seed) {
        java.util.Random rnd = new java.util.Random(seed);
        java.util.List<int[]> out = new java.util.ArrayList<>();
        int w = 1 + rnd.nextInt(3);
        int dz = -2 - rnd.nextInt(5);
        out.add(new int[] {-w, dz, w, dz, 2 + rnd.nextInt(2)});
        int want = 3 + rnd.nextInt(3);
        for (int tries = 0; out.size() < want + 1 && tries < 60; tries++) {
            boolean across = rnd.nextBoolean();
            int len = 1 + rnd.nextInt(4), thick = 1 + rnd.nextInt(2);
            int bw = across ? len : thick, bd = across ? thick : len;
            int x0 = -GEN_EDGE + rnd.nextInt(2 * GEN_EDGE - bw + 2);
            int z0 = -GEN_EDGE + rnd.nextInt(GEN_EDGE - bd + 1);
            int x1 = x0 + bw - 1, z1 = z0 + bd - 1;
            if (z1 > -1) continue;
            // у места появления (0, −11) — свободно 5×5
            if (x1 >= -2 && x0 <= 2 && z0 <= -9) continue;
            out.add(new int[] {x0, z0, x1, z1, 1 + rnd.nextInt(3)});
        }
        return out.toArray(new int[0][]);
    }

    /** По id (из настроек); неизвестный — склад. */
    public static DuelDesign byId(String id) {
        for (DuelDesign d : values()) if (d.id.equals(id)) return d;
        return WAREHOUSE;
    }

    /** Готовые дизайны (без «Случайной»). */
    public static DuelDesign[] fixed() {
        return java.util.Arrays.copyOf(values(), values().length - 1);
    }
}
