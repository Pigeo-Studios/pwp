package com.pigeostudios.pwp.warfare.build;

/**
 * Запас логистической машины (как в Squad): один бак на стройку и боеприпасы ({@code build + ammo <= capacity}),
 * машина выходит пополам. На мейне игрок сам выбирает расклад ({@link #SPLITS}: всё стройкой … всё патронами), у
 * своего ФОБа выгружает сразу всё (сколько влезет) и может забрать с ФОБа по {@link #STEP} (перенос между ФОБами).
 */
public final class TruckSupply {
    private TruckSupply() {}

    /** Ёмкость грузовика по умолчанию (стройка + боеприпасы). */
    public static final int CAPACITY = 1000;

    /** Сколько переносит одно нажатие «Выгрузить / Загрузить». */
    public static final int STEP = 250;

    /** Скорость переноса, очков в секунду (как удержание в Squad: 250 — за 5 с). */
    public static final int RATE_PER_SECOND = 50;

    /** Шаг к цели: не больше {@code rate} за раз, в обе стороны. */
    public static int stepTowards(int current, int target, int rate) {
        int r = Math.max(0, rate);
        if (current < target) return Math.min(target, current + r);
        if (current > target) return Math.max(target, current - r);
        return current;
    }

    /** Расклады загрузки на мейне — доля стройки, %. */
    public static final int[] SPLITS = {100, 75, 50, 25, 0};

    /** Сколько выгрузить из машины ({@code have}) в ФОБ с пулом {@code fobPool}: всё, что влезет до {@link FobSupply#CAP}. */
    public static int unload(int have, int fobPool) {
        int room = Math.max(0, FobSupply.CAP - Math.max(0, fobPool));
        return Math.max(0, Math.min(have, room));
    }

    /**
     * «Выгрузить всё»: из какого запаса машины выгружать сейчас — сначала стройку, а если пул стройки ФОБа полон или
     * стройки в машине нет — патроны. Раньше при полном пуле стройки выгрузка кончалась, и патроны оставались в машине.
     *
     * @return {@code true} — стройку, {@code false} — патроны, {@code null} — выгружать нечего или некуда
     */
    public static Boolean unloadAllBuild(int build, int ammo, int fobBuild, int fobAmmo) {
        if (unload(build, fobBuild) > 0) return Boolean.TRUE;
        if (unload(ammo, fobAmmo) > 0) return Boolean.FALSE;
        return null;
    }

    /** Стройка при раскладе {@code buildPercent} (остальное — боеприпасы); процент обрезается до 0..100. */
    public static int splitBuild(int capacity, int buildPercent) {
        int p = Math.max(0, Math.min(100, buildPercent));
        return Math.max(0, capacity) * p / 100;
    }

    /**
     * Сколько загрузить в машину: свободно {@code capacity - build - ammo}, источник отдаёт {@code available}
     * (мейн — {@link Integer#MAX_VALUE}).
     */
    public static int load(int build, int ammo, int capacity, int available) {
        int room = Math.max(0, capacity - Math.max(0, build) - Math.max(0, ammo));
        return Math.max(0, Math.min(Math.min(STEP, room), Math.max(0, available)));
    }

    /** Начальный запас: пополам. */
    public static int half(int capacity) {
        return Math.max(0, capacity) / 2;
    }
}
