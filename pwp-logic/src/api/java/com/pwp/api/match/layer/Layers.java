package com.pwp.api.match.layer;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.pwp.api.match.GameModes;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Слои карты из её {@code map_config.json} (массив {@code layers}) и обратно в JSON (файл лобби → матч).
 *
 * <p>Пример записи (всё, кроме {@code mode}, необязательно):
 *
 * <pre>{@code
 * "layers": [
 *   { "id": "takmachka_aas_v1",    "mode": "aas" },
 *   { "id": "takmachka_raas_dusk", "mode": "raas", "time": "dusk", "weather": "rain" },
 *   { "id": "takmachka_aas_night", "mode": "aas",  "time": "night", "nvg": "leaders", "minPlayers": 16 },
 *   { "id": "takmachka_micro_fog", "mode": "micro", "weather": "fog", "fog": 80 },
 *   { "id": "takmachka_aas_halloween", "mode": "aas", "time": "night", "weather": "fog", "event": "halloween" }
 * ]
 * }</pre>
 *
 * <p>Карта без {@code layers} (старый формат) получает слои «по умолчанию» — по одному на режим голосования
 * ({@link GameModes#votable}) и разминку, если она объявлена: день, ясно, {@code <карта>_<режим>}. Карта со
 * {@code layers}, объявившая {@code modes.warmup}, но без слоя разминки, получает его так же — иначе сидинг не
 * запустит «Разминку».
 */
public final class Layers {
    public static final String KEY = "layers";
    /** Слой матча в {@code lobby_settings.json} и в map_config матча (пишет лобби). */
    public static final String KEY_ONE = "layer";

    /** Слой, который играет матч: {@code root.layer} (пишет лобби); нет/битый — null (день, ясно). */
    public static Layer current(JsonObject mapRoot, List<String> errors) {
        JsonElement e = mapRoot == null ? null : mapRoot.get(KEY_ONE);
        if (e == null || !e.isJsonObject()) return null;
        return fromJson(e.getAsJsonObject(), errors);
    }

    private Layers() {}

    /** Слои карты; ошибки формата — в {@code errors} («layers[2].time: …»), битая запись пропускается. */
    public static List<Layer> parse(JsonObject root, List<String> errors) {
        String map = str(root, "name");
        if (map == null || map.isBlank()) {
            errors.add("name: нет имени карты");
            return List.of();
        }
        Set<String> declared = declaredModes(root);
        Set<String> patterns = patternNames(root);
        List<Layer> out = new ArrayList<>();
        JsonElement arr = root.get(KEY);
        if (arr != null && !arr.isJsonNull()) {
            if (!arr.isJsonArray()) {
                errors.add(KEY + ": должен быть массив");
            } else {
                Set<String> ids = new HashSet<>();
                JsonArray a = arr.getAsJsonArray();
                for (int i = 0; i < a.size(); i++) {
                    String at = KEY + "[" + i + "]";
                    if (!a.get(i).isJsonObject()) {
                        errors.add(at + ": должен быть объект");
                        continue;
                    }
                    Layer l = read(a.get(i).getAsJsonObject(), map, declared, patterns, at, errors);
                    if (l == null) continue;
                    if (!ids.add(l.id())) {
                        errors.add(at + ".id: повтор «" + l.id() + "»");
                        continue;
                    }
                    out.add(l);
                }
            }
        }
        if (out.isEmpty()) return defaults(map, declared);
        if (GameModes.declared(declared, GameModes.WARMUP) && out.stream().noneMatch(Layer::warmup)) {
            out.add(Layer.basic(defaultId(map, GameModes.WARMUP.id()), map, GameModes.WARMUP.id()));
        }
        return List.copyOf(out);
    }

    /** Слои старой карты без {@code layers}: режимы голосования + разминка. */
    public static List<Layer> defaults(String map, Set<String> declared) {
        List<Layer> out = new ArrayList<>();
        for (GameModes.Mode m : GameModes.votable(declared)) out.add(Layer.basic(defaultId(map, m.id()), map, m.id()));
        if (GameModes.declared(declared, GameModes.WARMUP)) {
            out.add(Layer.basic(defaultId(map, GameModes.WARMUP.id()), map, GameModes.WARMUP.id()));
        }
        return List.copyOf(out);
    }

    /** id слоя по умолчанию: {@code <карта>_<режим>} в допустимых символах. */
    public static String defaultId(String map, String mode) {
        String s = (map + "_" + mode).toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_]", "_");
        return s.length() > 48 ? s.substring(0, 48) : s;
    }

    private static Layer read(
            JsonObject o, String map, Set<String> declared, Set<String> patterns, String at, List<String> errors) {
        int before = errors.size();
        String mode = str(o, "mode");
        GameModes.Mode m = GameModes.byId(mode);
        if (m == null) {
            errors.add(at + ".mode: неизвестный режим «" + mode + "»");
        } else if (m.optIn() && !GameModes.declared(declared, m)) {
            errors.add(at + ".mode: режим «" + m.id() + "» не объявлен в modes карты");
        }
        String id = str(o, "id");
        if (id == null && m != null) id = defaultId(map, m.id());
        if (id == null || !Layer.ID.matcher(id).matches()) errors.add(at + ".id: нужно [a-z0-9_]{1,48}");
        String pattern = str(o, "pattern");
        if (pattern != null && !patterns.contains(pattern.toLowerCase(Locale.ROOT))) {
            errors.add(at + ".pattern: нет паттерна «" + pattern + "» в capturePointPatterns");
        }
        LayerTime time = LayerTime.parse(str(o, "time"), LayerTime.DAY);
        if (time == null) errors.add(at + ".time: dawn | day | dusk | night");
        LayerWeather weather = LayerWeather.parse(str(o, "weather"), LayerWeather.CLEAR);
        if (weather == null) errors.add(at + ".weather: clear | rain | storm | fog | snow");
        String cycle = str(o, "cycle");
        boolean slow = "slow".equalsIgnoreCase(cycle);
        if (cycle != null && !slow && !"fixed".equalsIgnoreCase(cycle)) errors.add(at + ".cycle: fixed | slow");
        Layer.Nvg nvg = Layer.Nvg.parse(str(o, "nvg"), time == null ? Layer.Nvg.NONE : Layer.defaultNvg(time));
        if (nvg == null) errors.add(at + ".nvg: none | leaders | all");
        int fog = intOr(o, "fog", 0, at, errors);
        if (fog != 0 && (fog < Layer.MIN_FOG || fog > Layer.MAX_FOG)) {
            errors.add(at + ".fog: " + Layer.MIN_FOG + "…" + Layer.MAX_FOG + " блоков (0 — по погоде)");
        }
        int minP = intOr(o, "minPlayers", 0, at, errors);
        int maxP = intOr(o, "maxPlayers", 0, at, errors);
        if (minP < 0 || maxP < 0 || (maxP > 0 && minP > maxP)) errors.add(at + ".minPlayers/maxPlayers: 0 ≤ min ≤ max");
        int weight = intOr(o, "weight", Layer.DEFAULT_WEIGHT, at, errors);
        if (weight < 1 || weight > Layer.MAX_WEIGHT) errors.add(at + ".weight: 1…" + Layer.MAX_WEIGHT);
        List<String> factions = strings(o, "factions", at, errors);
        for (String f : factions) {
            if (!f.matches("[a-z0-9_]{1,32}")) errors.add(at + ".factions: «" + f + "» — нужно [a-z0-9_]");
        }
        if (factions.size() == 1)
            errors.add(at + ".factions: одна фракция — нужно две (стороны) или больше (голосование)");
        if (factions.size() == 2 && factions.get(0).equals(factions.get(1))) errors.add(at + ".factions: одна и та же");
        String event = str(o, "event");
        if (event != null) event = event.toLowerCase(Locale.ROOT);
        if (event != null && !event.matches("[a-z0-9_]{1,32}")) errors.add(at + ".event: нужно [a-z0-9_]");
        if (errors.size() != before) return null;
        return new Layer(
                id,
                map,
                m.id(),
                pattern,
                factions,
                time,
                slow,
                weather,
                fog,
                nvg,
                minP,
                maxP,
                weight,
                event == null ? null : event.toLowerCase(Locale.ROOT));
    }

    // ---------- лобби → матч ----------

    /** Слой целиком (матчу не нужен map_config лобби, чтобы знать небо). */
    public static JsonObject toJson(Layer l) {
        JsonObject o = new JsonObject();
        o.addProperty("id", l.id());
        o.addProperty("map", l.map());
        o.addProperty("mode", l.mode());
        if (l.pattern() != null) o.addProperty("pattern", l.pattern());
        if (!l.factions().isEmpty()) {
            JsonArray f = new JsonArray();
            l.factions().forEach(f::add);
            o.add("factions", f);
        }
        o.addProperty("time", l.time().id());
        o.addProperty("cycle", l.cycle() ? "slow" : "fixed");
        o.addProperty("weather", l.weather().id());
        if (l.fog() > 0) o.addProperty("fog", l.fog());
        o.addProperty("nvg", l.nvg().id());
        if (l.minPlayers() > 0) o.addProperty("minPlayers", l.minPlayers());
        if (l.maxPlayers() > 0) o.addProperty("maxPlayers", l.maxPlayers());
        if (l.weight() != Layer.DEFAULT_WEIGHT) o.addProperty("weight", l.weight());
        if (l.event() != null) o.addProperty("event", l.event());
        return o;
    }

    /**
     * Слой из файла лобби. Режим и паттерн уже проверило лобби по своей карте — здесь только формат; null — битый
     * (причины в {@code errors}).
     */
    public static Layer fromJson(JsonObject o, List<String> errors) {
        if (o == null) return null;
        String map = str(o, "map");
        if (map == null || map.isBlank()) {
            errors.add("layer.map");
            return null;
        }
        Set<String> anyMode = new HashSet<>();
        for (GameModes.Mode m : GameModes.all()) anyMode.add(m.id());
        String pattern = str(o, "pattern");
        Set<String> patterns = pattern == null ? Set.of() : Set.of(pattern.toLowerCase(Locale.ROOT));
        return read(o, map, anyMode, patterns, "layer", errors);
    }

    // ---------- разбор ----------

    static Set<String> declaredModes(JsonObject root) {
        Set<String> out = new HashSet<>();
        JsonElement e = root.get("modes");
        if (e != null && e.isJsonObject()) {
            for (String k : e.getAsJsonObject().keySet()) out.add(k.toLowerCase(Locale.ROOT));
        }
        return out;
    }

    static Set<String> patternNames(JsonObject root) {
        Set<String> out = new HashSet<>();
        JsonElement e = root.get("capturePointPatterns");
        if (e != null && e.isJsonArray()) {
            for (JsonElement p : e.getAsJsonArray()) {
                if (!p.isJsonObject()) continue;
                String n = str(p.getAsJsonObject(), "name");
                if (n != null) out.add(n.toLowerCase(Locale.ROOT));
            }
        }
        return out;
    }

    private static String str(JsonObject o, String key) {
        JsonElement e = o.get(key);
        if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isString()) return null;
        String s = e.getAsString().trim();
        return s.isEmpty() ? null : s;
    }

    private static int intOr(JsonObject o, String key, int def, String at, List<String> errors) {
        JsonElement e = o.get(key);
        if (e == null || e.isJsonNull()) return def;
        if (!e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber()) {
            errors.add(at + "." + key + ": нужно целое число");
            return def;
        }
        double d = e.getAsDouble();
        if (d != Math.rint(d) || Math.abs(d) > 1_000_000) {
            errors.add(at + "." + key + ": нужно целое число");
            return def;
        }
        return (int) d;
    }

    private static List<String> strings(JsonObject o, String key, String at, List<String> errors) {
        JsonElement e = o.get(key);
        if (e == null || e.isJsonNull()) return List.of();
        if (!e.isJsonArray()) {
            errors.add(at + "." + key + ": нужен массив строк");
            return List.of();
        }
        List<String> out = new ArrayList<>();
        for (JsonElement x : e.getAsJsonArray()) {
            if (x.isJsonPrimitive() && x.getAsJsonPrimitive().isString()) {
                out.add(x.getAsString().trim().toLowerCase(Locale.ROOT));
            } else {
                errors.add(at + "." + key + ": нужен массив строк");
            }
        }
        return out;
    }
}
