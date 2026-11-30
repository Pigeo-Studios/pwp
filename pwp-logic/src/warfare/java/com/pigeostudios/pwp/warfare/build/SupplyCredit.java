package com.pigeostudios.pwp.warfare.build;

/**
 * Засчитанный подвоз (этап 4 ROADMAP): очки и XP — только за снабжение, привезённое с мейна (грузовик выходит
 * загруженным и пополняется на мейне) и выгруженное в свой ФОБ. Взятое с ФОБа помечено в машине
 * ({@code fobLoaded}) и при выгрузке не засчитывается: перекладывание ФОБ → грузовик → ФОБ (тот же или соседний)
 * очков не даёт. Выгрузка берёт сначала помеченное (в пользу честности).
 */
public final class SupplyCredit {
    private SupplyCredit() {}

    /** Итог выгрузки: сколько засчитать и сколько помеченного осталось в машине. */
    public record Unload(int credited, int fobLoadedLeft) {}

    /** Выгружено {@code moved} единиц из машины, в которой {@code fobLoaded} помеченных (взятых с ФОБа). */
    public static Unload unload(int moved, int fobLoaded) {
        int m = Math.max(0, moved);
        int f = Math.max(0, fobLoaded);
        int fromFob = Math.min(m, f);
        return new Unload(m - fromFob, f - fromFob);
    }

    /** Загружено {@code moved} с ФОБа: помеченного становится больше, но не больше, чем всего в машине. */
    public static int loadFromFob(int fobLoaded, int moved, int totalInTruck) {
        return Math.max(0, Math.min(Math.max(0, totalInTruck), Math.max(0, fobLoaded) + Math.max(0, moved)));
    }

    /** Перераспределение на мейне: помеченное остаётся (не больше, чем всего в машине). */
    public static int afterMainSplit(int fobLoaded, int totalInTruck) {
        return Math.max(0, Math.min(fobLoaded, Math.max(0, totalInTruck)));
    }
}
