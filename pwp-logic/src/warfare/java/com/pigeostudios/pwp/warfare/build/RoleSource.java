package com.pigeostudios.pwp.warfare.build;

import java.util.Locale;
import java.util.Set;

/**
 * Где можно сменить роль живым (как в Squad) и какие роли там доступны. Платит источник с пулом боеприпасов (ФОБ,
 * ящик боеприпасов) — {@link FobSupply#roleChange}; мейн и техника — бесплатно (у техники PWP нет своего пула).
 */
public final class RoleSource {
    private RoleSource() {}

    public enum Kind {
        /** Своя мейн-зона: любая роль, бесплатно. */
        MAIN,
        /** Свой ФОБ (радио) — любая роль, за боеприпасы ФОБа. */
        FOB,
        /** Свой ящик боеприпасов — любая роль, за боеприпасы ящика. */
        AMMO_CRATE,
        /** Бронетехника и транспортный вертолёт (APC/IFV/HELI_TRANSPORT) — любая роль. */
        ARMOR,
        /** Прочая техника — только роли экипажа. */
        VEHICLE
    }

    /** Роли экипажа (база имени кита без варианта «(…)»). */
    private static final Set<String> CREW = Set.of("pilot", "mechanic", "pilot officer", "mechanic officer");

    /** Категория машины → вид источника. */
    public static Kind ofVehicle(String category) {
        String c = category == null ? "" : category.trim().toUpperCase(Locale.ROOT);
        return switch (c) {
            case "APC", "IFV", "HELI_TRANSPORT" -> Kind.ARMOR;
            default -> Kind.VEHICLE;
        };
    }

    /** Кит — роль экипажа (вариант «Pilot (CAS)» — тоже). */
    public static boolean isCrewRole(String kit) {
        if (kit == null) return false;
        String k = kit.toLowerCase(Locale.ROOT).trim();
        int p = k.indexOf(" (");
        if (p > 0) k = k.substring(0, p);
        return CREW.contains(k);
    }

    /** Доступна ли роль у источника. */
    public static boolean allows(Kind source, String kit) {
        return source != Kind.VEHICLE || isCrewRole(kit);
    }

    /** Источник платит из своего пула боеприпасов. */
    public static boolean paid(Kind source) {
        return source == Kind.FOB || source == Kind.AMMO_CRATE;
    }
}
