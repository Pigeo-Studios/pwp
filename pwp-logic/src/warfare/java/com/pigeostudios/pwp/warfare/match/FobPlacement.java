package com.pigeostudios.pwp.warfare.match;

import java.util.Collection;

/**
 * Где можно поставить радио ФОБа относительно мейнов (как в Squad: ФОБ в мейне не ставят — мейн и так даёт
 * возрождение и снабжение, а ФОБ «под забором» мейна — бесплатный второй мейн). Финальная проверка 30.11: радио
 * ставилось прямо в своём мейне.
 *
 * <ul>
 *   <li>внутри любого мейна (своего или вражеского) — нельзя;
 *   <li>ближе {@link #OWN_MAIN_BUFFER} блоков к границе своего мейна по горизонтали — нельзя (в Squad ФОБ у ворот
 *       мейна бессмыслен; на наших картах ~150 блоков между ФОБами — буфер в пятую часть этого).
 * </ul>
 *
 * Мейны — столбы (по высоте не проверяются): коробка или цилиндр ({@code CYLINDER}: центр и радиус по X).
 */
public final class FobPlacement {
    /** Своему ФОБу не ближе стольких блоков к границе своего мейна (по горизонтали). */
    public static final int OWN_MAIN_BUFFER = 30;

    /** Бойцы своего отряда считаются «рядом» в стольких блоках от места радио (по горизонтали и высоте). */
    public static final int MATES_RADIUS = 10;

    private FobPlacement() {}

    /**
     * Сколько бойцов своего отряда должно стоять рядом, чтобы поставить радио (как в Squad: ФОБ — дело отряда, а
     * не одиночки): командиру отряда пехоты — 1, командиру экипажа или звена пилотов — 3 (экипаж ФОБы не строит).
     * В малом режиме («Разминка», «Стычка», «Плацдарм») и на стрельбище требования нет: там в отряде может быть
     * один человек.
     *
     * @param roleKey ключ роли лидера ({@code RoleRank.roleKey}): {@code mechanic_officer}, {@code pilot_officer} …
     */
    public static int matesNeeded(String roleKey, boolean smallMode) {
        if (smallMode) return 0;
        String r = roleKey == null ? "" : roleKey;
        return r.equals("mechanic_officer") || r.equals("pilot_officer") ? 3 : 1;
    }

    /** Почему нельзя (ключ lang — {@code pwpwarfare.msg.radio.fob_<имя в нижнем регистре>}); {@link #OK} — можно. */
    public enum Verdict {
        OK,
        IN_OWN_MAIN,
        NEAR_OWN_MAIN,
        IN_ENEMY_MAIN
    }

    /** Мейн-зона в плане: границы по X/Z, своя ли, цилиндр ли. */
    public record Zone(boolean own, boolean cylinder, double minX, double minZ, double maxX, double maxZ) {}

    /** Можно ли ставить радио в точке ({@code x}, {@code z}) — центр блока. */
    public static Verdict check(double x, double z, Collection<Zone> zones) {
        if (zones == null) return Verdict.OK;
        boolean near = false;
        for (Zone zn : zones) {
            if (zn == null) continue;
            double d = distanceOutside(zn, x, z);
            if (d <= 0) return zn.own() ? Verdict.IN_OWN_MAIN : Verdict.IN_ENEMY_MAIN;
            if (zn.own() && d < OWN_MAIN_BUFFER) near = true;
        }
        return near ? Verdict.NEAR_OWN_MAIN : Verdict.OK;
    }

    /** Расстояние от точки до зоны по горизонтали: 0 — внутри или на границе. */
    static double distanceOutside(Zone zn, double x, double z) {
        if (zn.cylinder()) {
            double cx = (zn.minX() + zn.maxX()) / 2.0;
            double cz = (zn.minZ() + zn.maxZ()) / 2.0;
            double r = (zn.maxX() - zn.minX()) / 2.0;
            return Math.max(0, Math.hypot(x - cx, z - cz) - r);
        }
        double dx = Math.max(0, Math.max(zn.minX() - x, x - zn.maxX()));
        double dz = Math.max(0, Math.max(zn.minZ() - z, z - zn.maxZ()));
        return Math.hypot(dx, dz);
    }
}
