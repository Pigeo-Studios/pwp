package com.pigeostudios.pwp.warfare.vehicles;

import java.util.List;
import java.util.Locale;

/**
 * Значок дивизии на заставке старта боя и экране «наша против вражеской»: тип по id дивизии (armored, mechanized…),
 * а если id ничего не говорит — по составу техники. PNG — {@code textures/gui/divisions/<ключ>.png} из
 * {@code tools/generate_division_icons.py} (список ключей = {@link #KEYS}, тест {@code DivisionIconTest}).
 */
public final class DivisionIcon {
    public static final String ARMORED = "armored";
    public static final String MECHANIZED = "mechanized";
    public static final String MOTORIZED = "motorized";
    public static final String COMBINED = "combined";
    public static final String AIR = "air";
    public static final String LOGISTICS = "logistics";
    public static final String INFANTRY = "infantry";

    public static final List<String> KEYS = List.of(ARMORED, MECHANIZED, MOTORIZED, COMBINED, AIR, LOGISTICS, INFANTRY);

    private DivisionIcon() {}

    public static String of(Division d) {
        if (d == null) return INFANTRY;
        String byId = byId(d.id());
        return byId != null ? byId : byVehicles(d.vehicles());
    }

    /** По id дивизии (имя файла в {@code content/factions/<ф>/divisions}); null — id не подсказывает. */
    static String byId(String id) {
        if (id == null) return null;
        String s = id.toLowerCase(Locale.ROOT);
        if (s.contains("armor") || s.contains("tank")) return ARMORED;
        if (s.contains("mech")) return MECHANIZED;
        if (s.contains("light") || s.contains("motor")) return MOTORIZED;
        if (s.contains("comb")) return COMBINED;
        if (s.contains("air") || s.contains("heli")) return AIR;
        if (s.contains("logist") || s.contains("support")) return LOGISTICS;
        if (s.contains("infantry") || s.contains("rifle")) return INFANTRY;
        return null;
    }

    /** По составу: танки → бронетанковая, БМП/БТР → механизированная, вертолёты → аэромобильная… */
    static String byVehicles(List<Division.Entry> vehicles) {
        int tanks = 0, armor = 0, wheels = 0, heli = 0, supply = 0;
        if (vehicles != null) {
            for (Division.Entry e : vehicles) {
                String r = e.role();
                int n = e.count();
                if (r.equals("TANK")) tanks += n;
                else if (r.equals("IFV") || r.equals("APC")) armor += n;
                else if (r.equals("MRAP") || r.equals("TRANSPORT")) wheels += n;
                else if (r.startsWith("HELI")) heli += n;
                else if (r.equals("SUPPLY")) supply += n;
            }
        }
        if (tanks >= 2) return ARMORED;
        if (heli >= 3 && tanks == 0) return AIR;
        if (tanks >= 1 && armor >= 1 && heli >= 1) return COMBINED;
        if (armor >= 2) return MECHANIZED;
        if (supply >= 3 && supply > wheels) return LOGISTICS;
        if (wheels >= 1) return MOTORIZED;
        return INFANTRY;
    }
}
