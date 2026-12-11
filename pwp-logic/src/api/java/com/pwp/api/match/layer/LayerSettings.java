package com.pwp.api.match.layer;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * Пул и ротация слоёв лобби — {@code config/pwp-layers.json} (отдельно от {@code pwp-server.json}: тут же живёт
 * состояние — история и «следующий слой», их пишет лобби после каждого боя). Правят пульт PWP (раздел «Слои») и F6 →
 * «Лобби» → «Слои».
 *
 * <pre>
 * {
 *   "vote": true,         // голосование за слой; false — ротация: следующий слой без голосования
 *   "options": 3,         // вариантов в голосовании (1…4)
 *   "noRepeat": 2,        // столько последних слоёв не предлагать снова
 *   "pool": [],           // id включённых слоёв; пусто — все слои карт
 *   "events": [],         // идущие события («halloween») — их слои попадают в голосование
 *   "next": "",           // следующий слой без голосования (раз; ставит админ)
 *   "history": [],        // последние сыгранные слои, новый первым (пишет лобби)
 *   "factionHistory": []  // фракции последних раундов, новые первыми (FactionRotation, пишет лобби)
 * }
 * </pre>
 */
public record LayerSettings(
        boolean vote,
        int options,
        int noRepeat,
        List<String> pool,
        List<String> events,
        String next,
        List<String> history,
        List<String> factionHistory) {

    public static final String FILE_NAME = "pwp-layers.json";

    public static final LayerSettings DEFAULT = new LayerSettings(
            true,
            LayerPool.DEFAULT_OPTIONS,
            LayerPool.DEFAULT_NO_REPEAT,
            List.of(),
            List.of(),
            "",
            List.of(),
            List.of());

    public LayerSettings {
        options = Math.max(1, Math.min(LayerPool.MAX_OPTIONS, options));
        noRepeat = Math.max(0, Math.min(LayerPool.HISTORY, noRepeat));
        pool = clean(pool);
        events = clean(events);
        next = next == null ? "" : next.trim().toLowerCase(Locale.ROOT);
        history = history == null ? List.of() : List.copyOf(history);
        factionHistory = factionHistory == null ? List.of() : List.copyOf(factionHistory);
    }

    public LayerSettings withNext(String v) {
        return new LayerSettings(vote, options, noRepeat, pool, events, v, history, factionHistory);
    }

    public LayerSettings withPool(List<String> v) {
        return new LayerSettings(vote, options, noRepeat, v, events, next, history, factionHistory);
    }

    public LayerSettings withVote(boolean v) {
        return new LayerSettings(v, options, noRepeat, pool, events, next, history, factionHistory);
    }

    /** Бой на слое начался: в историю, «следующий» снят, если это он. */
    public LayerSettings played(String layerId) {
        String n = layerId != null && layerId.equalsIgnoreCase(next) ? "" : next;
        return new LayerSettings(
                vote, options, noRepeat, pool, events, n, LayerPool.remember(history, layerId), factionHistory);
    }

    /** Раунд начался с этими сторонами: в историю фракций ({@link FactionRotation}). */
    public LayerSettings playedFactions(String blue, String red) {
        return new LayerSettings(
                vote,
                options,
                noRepeat,
                pool,
                events,
                next,
                history,
                FactionRotation.remember(factionHistory, blue, red));
    }

    /** Вход выбора {@link LayerPool}. */
    public LayerPool.Request request(List<Layer> layers, int online, int seedingBelow) {
        return new LayerPool.Request(layers, pool, online, seedingBelow, events, history, noRepeat, options);
    }

    public JsonObject toJson() {
        JsonObject o = new JsonObject();
        o.addProperty("vote", vote);
        o.addProperty("options", options);
        o.addProperty("noRepeat", noRepeat);
        o.add("pool", array(pool));
        o.add("events", array(events));
        o.addProperty("next", next);
        o.add("history", array(history));
        o.add("factionHistory", array(factionHistory));
        return o;
    }

    /** Разбор; битые поля — по умолчанию + запись в {@code warnings}. */
    public static LayerSettings fromJson(JsonObject o, List<String> warnings) {
        if (o == null) return DEFAULT;
        return new LayerSettings(
                bool(o, "vote", DEFAULT.vote, warnings),
                integer(o, "options", DEFAULT.options, warnings),
                integer(o, "noRepeat", DEFAULT.noRepeat, warnings),
                strings(o, "pool", warnings),
                strings(o, "events", warnings),
                str(o, "next", warnings),
                strings(o, "history", warnings),
                strings(o, "factionHistory", warnings));
    }

    /** Прочитать файл; нет файла — по умолчанию (и файл создаётся, если {@code create}). */
    public static LayerSettings load(Path configDir, boolean create, Consumer<String> log) {
        Path file = configDir.resolve(FILE_NAME);
        if (!Files.isRegularFile(file)) {
            if (create) save(configDir, DEFAULT, log);
            return DEFAULT;
        }
        try {
            JsonObject raw = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8))
                    .getAsJsonObject();
            List<String> warnings = new ArrayList<>();
            LayerSettings s = fromJson(raw, warnings);
            for (String w : warnings) log.accept(file + ": " + w + " — взято по умолчанию");
            return s;
        } catch (IOException | JsonParseException | IllegalStateException e) {
            log.accept(file + " не прочитан (" + e.getMessage() + ") — слои по умолчанию, файл не трогаю");
            return DEFAULT;
        }
    }

    /** Записать атомарно (tmp → move). */
    public static boolean save(Path configDir, LayerSettings s, Consumer<String> log) {
        Path file = configDir.resolve(FILE_NAME);
        Path tmp = configDir.resolve(FILE_NAME + ".tmp");
        try {
            Files.createDirectories(configDir);
            Files.writeString(
                    tmp, new GsonBuilder().setPrettyPrinting().create().toJson(s.toJson()), StandardCharsets.UTF_8);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            return true;
        } catch (IOException e) {
            log.accept(file + " не записан: " + e.getMessage());
            return false;
        }
    }

    private static List<String> clean(List<String> in) {
        if (in == null) return List.of();
        List<String> out = new ArrayList<>();
        for (String s : in) {
            if (s == null) continue;
            String t = s.trim().toLowerCase(Locale.ROOT);
            if (!t.isEmpty() && !out.contains(t)) out.add(t);
        }
        return List.copyOf(out);
    }

    private static JsonArray array(List<String> v) {
        JsonArray a = new JsonArray();
        v.forEach(a::add);
        return a;
    }

    private static boolean bool(JsonObject o, String key, boolean def, List<String> warnings) {
        JsonElement e = o.get(key);
        if (e == null) return def;
        if (e.isJsonPrimitive() && e.getAsJsonPrimitive().isBoolean()) return e.getAsBoolean();
        warnings.add(key + ": ожидалось true/false");
        return def;
    }

    private static int integer(JsonObject o, String key, int def, List<String> warnings) {
        JsonElement e = o.get(key);
        if (e == null) return def;
        if (e.isJsonPrimitive() && e.getAsJsonPrimitive().isNumber()) {
            double d = e.getAsDouble();
            if (d == Math.rint(d) && Math.abs(d) < 1000) return (int) d;
        }
        warnings.add(key + ": ожидалось целое");
        return def;
    }

    private static String str(JsonObject o, String key, List<String> warnings) {
        JsonElement e = o.get(key);
        if (e == null || e.isJsonNull()) return "";
        if (e.isJsonPrimitive() && e.getAsJsonPrimitive().isString()) return e.getAsString();
        warnings.add(key + ": ожидалась строка");
        return "";
    }

    private static List<String> strings(JsonObject o, String key, List<String> warnings) {
        JsonElement e = o.get(key);
        if (e == null || e.isJsonNull()) return List.of();
        List<String> out = new ArrayList<>();
        if (e.isJsonPrimitive() && e.getAsJsonPrimitive().isString()) {
            // пульт пишет список строкой «a, b, c»
            for (String s : e.getAsString().split("[,\\s]+")) if (!s.isBlank()) out.add(s);
            return out;
        }
        if (!e.isJsonArray()) {
            warnings.add(key + ": ожидался массив строк");
            return out;
        }
        for (JsonElement x : e.getAsJsonArray()) {
            if (x.isJsonPrimitive() && x.getAsJsonPrimitive().isString()) out.add(x.getAsString());
            else warnings.add(key + ": ожидался массив строк");
        }
        return out;
    }
}
