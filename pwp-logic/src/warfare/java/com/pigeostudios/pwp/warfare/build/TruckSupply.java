package com.pigeostudios.pwp.warfare.build;

/**
 * Запас логистической машины (как в Squad): один бак на стройку и боеприпасы ({@code build + ammo <= capacity}),
 * машина выходит пополам. Выгрузка — в ФОБ своей команды в радиусе стройки, загрузка — на мейне (бесплатно, из
 * бесконечного запаса) или с ФОБа (перенос между ФОБами). Одно нажатие в меню переносит {@link #STEP}.
 */
public final class TruckSupply {
    private TruckSupply() {}

    /** Ёмкость грузовика по умолчанию (стройка + боеприпасы). */
    public static final int CAPACITY = 1000;

    /** Сколько переносит одно нажатие «Выгрузить / Загрузить». */
    public static final int STEP = 250;

    /** Сколько выгрузить из машины ({@code have}) в ФОБ с пулом {@code fobPool} (потолок {@link FobSupply#CAP}). */
    public static int unload(int have, int fobPool) {
        int room = Math.max(0, FobSupply.CAP - Math.max(0, fobPool));
        return Math.max(0, Math.min(Math.min(STEP, have), room));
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
