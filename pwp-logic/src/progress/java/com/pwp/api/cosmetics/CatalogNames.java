package com.pwp.api.cosmetics;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.Locale;

/**
 * Имена предметов каталога выдачи без ключей lang (docs/STAFF_PLAN.md §6): у предмета core хранит {@code names_json}
 * вида {@code {"name":{"ru":…,"en":…,"uk":…},"desc":{…}}}. Предмет, созданный формой «Создать», показывается сразу —
 * без новой сборки и без ключа перевода. Порядок: язык клиента → ru → en → любой → id.
 */
public final class CatalogNames {
    public static final String NAME = "name";
    public static final String DESC = "desc";
    public static final int TEXT_MAX = 64;
    public static final int DESC_MAX = 200;

    private CatalogNames() {}

    /** Двухбуквенный язык из кода Minecraft ({@code ru_ru} → {@code ru}). */
    public static String lang(String code) {
        if (code == null || code.isBlank()) return "ru";
        String c = code.toLowerCase(Locale.ROOT);
        int u = c.indexOf('_');
        return u > 0 ? c.substring(0, u) : c;
    }

    /** Текст поля ({@link #NAME}/{@link #DESC}) из объекта имён; нет — пусто. */
    public static String pick(JsonObject names, String field, String langCode) {
        if (names == null || !names.has(field) || !names.get(field).isJsonObject()) return "";
        JsonObject m = names.getAsJsonObject(field);
        for (String l : new String[] {lang(langCode), "ru", "en"}) {
            if (m.has(l)
                    && m.get(l).isJsonPrimitive()
                    && !m.get(l).getAsString().isBlank()) {
                return m.get(l).getAsString();
            }
        }
        for (var en : m.entrySet()) {
            if (en.getValue().isJsonPrimitive() && !en.getValue().getAsString().isBlank()) {
                return en.getValue().getAsString();
            }
        }
        return "";
    }

    /** Разбор {@code names_json} (битый — пустой объект). */
    public static JsonObject parse(String json) {
        if (json == null || json.isBlank()) return new JsonObject();
        try {
            JsonElement e = JsonParser.parseString(json);
            return e.isJsonObject() ? e.getAsJsonObject() : new JsonObject();
        } catch (RuntimeException e) {
            return new JsonObject();
        }
    }

    /**
     * Имя предмета из ответа каталога: {@code item.names} (объект имён) или {@code item.names_json} (строка), иначе
     * {@code item.name}, иначе id.
     */
    public static String name(JsonObject item, String field, String langCode) {
        if (item == null) return "";
        JsonObject names = item.has("names") && item.get("names").isJsonObject()
                ? item.getAsJsonObject("names")
                : item.has("names_json") && item.get("names_json").isJsonPrimitive()
                        ? parse(item.get("names_json").getAsString())
                        : null;
        String s = pick(names, field, langCode);
        if (!s.isEmpty()) return s;
        if (NAME.equals(field) && item.has("name") && item.get("name").isJsonPrimitive()) {
            return item.get("name").getAsString();
        }
        return NAME.equals(field) && item.has("id") ? item.get("id").getAsString() : "";
    }

    /**
     * Проверка имён перед сохранением: имя хотя бы на одном языке, без {@code §} и управляющих, длины в пределах.
     * null — порядок, иначе код ошибки ({@code name}, {@code text}, {@code long}).
     */
    public static String validate(JsonObject names) {
        if (pick(names, NAME, "ru").isBlank()) return "name";
        for (String field : new String[] {NAME, DESC}) {
            if (names == null || !names.has(field) || !names.get(field).isJsonObject()) continue;
            for (var en : names.getAsJsonObject(field).entrySet()) {
                if (!en.getValue().isJsonPrimitive()) return "text";
                String v = en.getValue().getAsString();
                if (v.length() > (NAME.equals(field) ? TEXT_MAX : DESC_MAX)) return "long";
                for (int i = 0; i < v.length(); i++) {
                    char c = v.charAt(i);
                    if (c == '§' || Character.isISOControl(c)) return "text";
                }
            }
        }
        return null;
    }
}
