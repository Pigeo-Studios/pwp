package com.pigeostudios.pwp.warfare.kit;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.function.Supplier;

/**
 * Запас данных фракции на случай отказа core: последний удачный ответ core (киты; пул техники вместе с дивизиями)
 * лежит файлом в папке сервера, и матч без core стартует с ним, а не без китов. Здесь — формат файла и выбор
 * источника; чтение/запись файла и применение к миру — у вызывающего ({@code server/FactionDataLoader}).
 *
 * <p>Файл — JsonObject вручную (без Gson-маппинга POJO): {@code {"version":1,"faction":…,"kind":…,"savedAt":мс,
 * "response":{ответ core}}}. Повреждённому или чужому файлу не доверяем: {@link #read} бросает с причиной.
 */
public final class FactionDataCache {
    public static final int VERSION = 1;

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.ROOT);

    private FactionDataCache() {}

    /** Запас: ответ core и когда он сохранён (мс настенного времени). */
    public record Entry(JsonObject response, long savedAt) {}

    /** Откуда данные слота после очередного ответа core. */
    public enum Source {
        /** Core ответил — применить свежие данные (и переписать запас). */
        FRESH,
        /** Core не ответил, данных ещё нет — применить запас; повторы к core продолжаются. */
        CACHE,
        /** Core не ответил, запас уже применён — оставить его, ждать core. */
        KEEP,
        /** Core не ответил, запаса нет — ждать core (как раньше: матч без китов фракции). */
        NONE
    }

    /** Решение и запас, если его надо применить ({@code entry} не null только при {@link Source#CACHE}). */
    public record Choice(Source source, Entry entry) {}

    /** Ответ core годен: есть массив {@code data}. */
    public static boolean valid(JsonObject response) {
        return response != null && response.has("data") && response.get("data").isJsonArray();
    }

    /**
     * Что делать с ответом core. Запас читается лениво (только когда он нужен); {@code cache} может вернуть null —
     * запаса нет или он испорчен.
     */
    public static Choice choose(JsonObject response, boolean usingCache, Supplier<Entry> cache) {
        if (valid(response)) return new Choice(Source.FRESH, null);
        if (usingCache) return new Choice(Source.KEEP, null);
        Entry e = cache == null ? null : cache.get();
        return e != null ? new Choice(Source.CACHE, e) : new Choice(Source.NONE, null);
    }

    /** Имя файла запаса: {@code <kind>-<фракция>.json}, в имени только {@code [a-z0-9_-]}. */
    public static String fileName(String faction, String kind) {
        return safe(kind) + "-" + safe(faction) + ".json";
    }

    /** Содержимое файла запаса. */
    public static String write(String faction, String kind, JsonObject response, long savedAt) {
        JsonObject o = new JsonObject();
        o.addProperty("version", VERSION);
        o.addProperty("faction", faction);
        o.addProperty("kind", kind);
        o.addProperty("savedAt", savedAt);
        o.add("response", response);
        return o.toString();
    }

    /**
     * Запас из текста файла. Файл не той фракции/вида, другой версии, без годного ответа или с битым JSON —
     * {@link IllegalArgumentException} с причиной (вызывающий пишет WARN и работает без запаса).
     */
    public static Entry read(String text, String faction, String kind) {
        JsonElement root;
        try {
            root = JsonParser.parseString(text == null ? "" : text);
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("битый JSON: " + e.getMessage(), e);
        }
        if (root == null || !root.isJsonObject()) throw new IllegalArgumentException("не объект JSON");
        JsonObject o = root.getAsJsonObject();
        try {
            if (!o.has("version") || o.get("version").getAsInt() != VERSION)
                throw new IllegalArgumentException("версия " + o.get("version"));
            if (!o.has("faction") || !faction.equals(o.get("faction").getAsString()))
                throw new IllegalArgumentException("чужая фракция " + o.get("faction"));
            if (!o.has("kind") || !kind.equals(o.get("kind").getAsString()))
                throw new IllegalArgumentException("чужой вид " + o.get("kind"));
            long savedAt = o.has("savedAt") ? o.get("savedAt").getAsLong() : 0L;
            JsonObject response =
                    o.has("response") && o.get("response").isJsonObject() ? o.getAsJsonObject("response") : null;
            if (!valid(response)) throw new IllegalArgumentException("нет массива data");
            return new Entry(response, savedAt);
        } catch (IllegalStateException | UnsupportedOperationException | NumberFormatException e) {
            throw new IllegalArgumentException("неверные поля: " + e.getMessage(), e);
        }
    }

    /** Дата запаса для лога и персонала: {@code 2026-12-17 14:03}; нет даты — «?». */
    public static String dateText(long savedAt, ZoneId zone) {
        if (savedAt <= 0) return "?";
        return DATE.format(Instant.ofEpochMilli(savedAt).atZone(zone));
    }

    private static String safe(String s) {
        String low = s == null ? "" : s.toLowerCase(Locale.ROOT);
        StringBuilder b = new StringBuilder(low.length());
        for (int i = 0; i < low.length(); i++) {
            char c = low.charAt(i);
            b.append((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '_' || c == '-' ? c : '_');
        }
        return b.length() == 0 ? "_" : b.toString();
    }
}
