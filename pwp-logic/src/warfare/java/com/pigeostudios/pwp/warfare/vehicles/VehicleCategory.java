package com.pigeostudios.pwp.warfare.vehicles;

import java.util.Locale;

/**
 * Категория техники пула ({@code category} в content/…/vehicles.toml и роль слота карты): размер площадки и значок на
 * карте. Значки — {@code textures/gui/map_icons/<база>_g.png} (своя, синяя) / {@code _r.png} (чужая, видит только наблюдатель).
 */
public final class VehicleCategory {
    private VehicleCategory() {}

    /** Размер площадки: полуширина и высота проверки «площадка занята», в блоках. */
    public enum PadSize {
        S(2, 3),
        M(3, 4),
        L(4, 4),
        HELI(7, 6);

        public final int half;
        public final int height;

        PadSize(int half, int height) {
            this.half = half;
            this.height = height;
        }

        /** «s» / «HELI» → размер; пусто или неизвестное — null. */
        public static PadSize parse(String s) {
            if (s == null || s.isBlank()) return null;
            try {
                return valueOf(s.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                return null;
            }
        }
    }

    private static String norm(String category) {
        return category == null ? "" : category.trim().toUpperCase(Locale.ROOT);
    }

    /** Размер площадки по категории; {@code override} из map_config (поле slot.size) важнее. */
    public static PadSize padSize(String category, String override) {
        PadSize o = PadSize.parse(override);
        if (o != null) return o;
        return switch (norm(category)) {
            case "APC", "IFV", "TANK", "AA" -> PadSize.L;
            case "HELI_TRANSPORT", "HELI_ATTACK", "CAS_FIGHTER" -> PadSize.HELI;
            case "MOTORCYCLE" -> PadSize.S;
            default -> PadSize.M;
        };
    }

    /** База имени значка на карте; null — категории нет, берётся значок по маркеру машины. */
    public static String iconBase(String category) {
        return switch (norm(category)) {
            case "TRANSPORT" -> "transport";
            case "SUPPLY" -> "logistic";
            case "MRAP" -> "light_veh";
            case "APC" -> "apc";
            case "IFV" -> "ifv";
            case "TANK" -> "tank";
            case "AA" -> "aaa";
            case "HELI_TRANSPORT" -> "transport_helo";
            case "HELI_ATTACK" -> "attack_helo";
            case "MOTORCYCLE" -> "motorbike";
            default -> null;
        };
    }

    /**
     * Категория по старому типу маркера машины (APC, TANK, «Supply Truck»…) — для машин без категории пула; иначе
     * значок искался по несуществующему {@code default.png}. Неизвестное — лёгкая машина.
     */
    public static String ofLegacyType(String type) {
        String t = norm(type);
        if (t.contains("SUPPLY")) return "SUPPLY";
        if (t.contains("CAS HELI") || t.equals("ATTACK HELICOPTER")) return "HELI_ATTACK";
        if (t.contains("HELI")) return "HELI_TRANSPORT";
        if (t.equals("TANK")) return "TANK";
        if (t.equals("APC")) return "APC";
        if (t.contains("COMBAT VEHICLE") || t.contains("INFANTRY VEHICLE") || t.equals("SPG")) return "IFV";
        if (t.contains("ZU")) return "AA";
        if (t.contains("MOTORCYCLE")) return "MOTORCYCLE";
        return "MRAP";
    }

    /** Значок: своя — {@code _g}, чужая — {@code _r}. */
    public static String icon(String category, boolean friendly) {
        String base = iconBase(category);
        return base == null ? null : base + (friendly ? "_g" : "_r");
    }

    /** Ключ lang подписи категории ({@code pwpwarfare.vehicle.category.<cat>}); пусто — null. */
    public static String langKey(String category) {
        String c = norm(category);
        return c.isEmpty() ? null : "pwpwarfare.vehicle.category." + c.toLowerCase(Locale.ROOT);
    }
}
