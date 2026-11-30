package com.pigeostudios.pwp.warfare.layout;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * Своя раскладка режима в map_config: раздел {@code modes.<режим>} может заменить части раскладки карты на время
 * матча этого режима — малый участок «Плацдарм» с мейнами рядом с точками (на takmachka обычные мейны в ~2 км друг от
 * друга, без техники пешком не дойти). Точки режима — паттерн ({@code modes.<режим>.pattern}, выбирает лобби).
 *
 * <pre>
 * "modes": {"micro": {
 *   "pattern": "micro",                        // точки — capturePointPatterns[name = micro]
 *   "mainZones": [ {team, shape, pos1, pos2}, … ], // мейны режима вместо mainZones карты
 *   "spawns": {"BLUE": {"x":…, "z":…}, "RED": {…}}, // спавны мейнов; без "y" — на поверхности
 *   "mapBounds": {…},                          // необязательно: своя граница
 *   "vehicleSpawners": {…}                     // необязательно: площадки (без него — площадок нет)
 * }}
 * </pre>
 *
 * Правила наложения: ключ есть в разделе — заменяет ключ карты. Свои мейны без своих площадок снимают площадки
 * карты (они стоят в старых мейнах), свои мейны без своих спавнов снимают спавны карты (спавн выводится из центра
 * мейна, {@link LayoutDerive}). Карта без раздела или режим без этих ключей — раскладка карты как есть (обратно
 * совместимо). Исходный корень не меняется.
 */
public final class ModeLayout {
    public static final String MAIN_ZONES = "mainZones";
    public static final String SPAWNS = "spawns";
    public static final String MAP_BOUNDS = "mapBounds";
    public static final String VEHICLE_SPAWNERS = "vehicleSpawners";

    private ModeLayout() {}

    /** Раздел {@code modes.<mode>} корня (mode — {@code root.mode}); null — нет. */
    public static JsonObject section(JsonObject root) {
        if (root == null) return null;
        String mode = str(root, "mode");
        JsonObject modes = obj(root, "modes");
        if (mode == null || modes == null) return null;
        for (var e : modes.entrySet()) {
            if (e.getKey().equalsIgnoreCase(mode.trim()) && e.getValue().isJsonObject()) {
                return e.getValue().getAsJsonObject();
            }
        }
        return null;
    }

    /** Режим матча заменяет раскладку карты (свои мейны, спавны, граница или площадки). */
    public static boolean hasOwnLayout(JsonObject root) {
        JsonObject s = section(root);
        return s != null && (s.has(MAIN_ZONES) || s.has(SPAWNS) || s.has(MAP_BOUNDS) || s.has(VEHICLE_SPAWNERS));
    }

    /** Корень с наложенной раскладкой режима (копия); без своей раскладки — копия как есть. */
    public static JsonObject apply(JsonObject root) {
        JsonObject out = root.deepCopy();
        JsonObject s = section(root);
        if (s == null) return out;
        boolean ownMains = s.has(MAIN_ZONES) && s.get(MAIN_ZONES).isJsonArray();
        if (ownMains) {
            out.add(MAIN_ZONES, s.get(MAIN_ZONES).deepCopy());
            if (!s.has(VEHICLE_SPAWNERS)) out.remove(VEHICLE_SPAWNERS);
        }
        if (s.has(VEHICLE_SPAWNERS) && s.get(VEHICLE_SPAWNERS).isJsonObject()) {
            out.add(VEHICLE_SPAWNERS, s.get(VEHICLE_SPAWNERS).deepCopy());
        }
        if (s.has(MAP_BOUNDS) && s.get(MAP_BOUNDS).isJsonObject()) {
            out.add(MAP_BOUNDS, s.get(MAP_BOUNDS).deepCopy());
        }
        JsonObject spawns = obj(s, SPAWNS);
        if (spawns != null || ownMains) {
            JsonObject teams = obj(out, "teams");
            for (Team t : Team.values()) {
                JsonObject team = teams == null ? null : obj(teams, t.name());
                JsonObject sp = spawns == null ? null : obj(spawns, t.name());
                if (sp != null) {
                    if (teams == null) {
                        teams = new JsonObject();
                        out.add("teams", teams);
                    }
                    if (team == null) {
                        team = new JsonObject();
                        teams.add(t.name(), team);
                    }
                    team.add("spawn", sp.deepCopy());
                } else if (ownMains && team != null) {
                    team.remove("spawn");
                }
            }
        }
        return out;
    }

    private static JsonObject obj(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonObject() ? e.getAsJsonObject() : null;
    }

    private static String str(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : null;
    }
}
