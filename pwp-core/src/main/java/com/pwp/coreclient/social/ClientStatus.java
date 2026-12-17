package com.pwp.coreclient.social;

import com.google.gson.JsonObject;
import com.pwp.api.social.StatusLine;
import com.pwp.api.social.WhereNow;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;

/**
 * Строка статуса людей в игре (волна 3Б, шаг M) — то же правило {@link StatusLine} и те же слова, что на сайте, в
 * лаунчере и в Discord. Теги («Ищу пати», «В пати N/M», режим боя) приходят в ответах core о друзьях и клане
 * ({@code Presence.put}) — их запоминает {@link #read}; core уже отрезал лишнее по правилу видимости.
 */
public final class ClientStatus {
    /** Теги человека из последнего ответа core. */
    record Tags(boolean lfg, int partySize, int partyMax, String mode) {
        static final Tags NONE = new Tags(false, 0, 0, "");
    }

    private static final Map<String, Tags> TAGS = new ConcurrentHashMap<>();

    /** Слова — из lang игры ({@code pwp_core.status.*}, копия таблицы {@code StatusLine.WORDS}). */
    private static final StatusLine.Words WORDS = (w, args) -> I18n.get(StatusLine.langKey(w), args);

    private ClientStatus() {}

    /** Запомнить теги из записи core (друг, соклановец). */
    static void read(JsonObject o) {
        String uuid = str(o, "uuid").toLowerCase(Locale.ROOT);
        if (uuid.isEmpty()) return;
        TAGS.put(
                uuid,
                new Tags(
                        o.has("lfg")
                                && o.get("lfg").isJsonPrimitive()
                                && o.get("lfg").getAsBoolean(),
                        num(o, "partySize"),
                        num(o, "partyMax"),
                        str(o, "mode")));
    }

    /** Выход с сервера: теги людей — заново из ответов нового сервера. */
    public static void clear() {
        TAGS.clear();
    }

    /** Теги для фикстур галереи. */
    static void fixture(String uuid, boolean lfg, int size, int max, String mode) {
        TAGS.put(uuid.toLowerCase(Locale.ROOT), new Tags(lfg, size, max, mode));
    }

    /**
     * Строка статуса. {@code full} — карточка: место, карта и режим, пати, «Ищу пати»; иначе строка списка: место (в бою
     * — с картой) и «Ищу пати».
     */
    public static Component line(String uuid, String status, String mapId, boolean full) {
        Tags t = uuid == null ? Tags.NONE : TAGS.getOrDefault(uuid.toLowerCase(Locale.ROOT), Tags.NONE);
        StatusLine.Info i = new StatusLine.Info(
                WhereNow.parse(status),
                mapName(mapId),
                full ? modeName(t.mode()) : "",
                full ? t.partySize() : 0,
                t.partyMax(),
                t.lfg());
        return Component.literal(StatusLine.line(i, WORDS));
    }

    /** «Ищу пати» у человека. */
    public static boolean lfg(String uuid) {
        return uuid != null
                && TAGS.getOrDefault(uuid.toLowerCase(Locale.ROOT), Tags.NONE).lfg();
    }

    /** Слово места без тегов (пати в игре: LOBBY/MATCH/APP/OFFLINE). */
    public static Component place(String partyPresence) {
        String p = partyPresence == null ? "" : partyPresence.toUpperCase(Locale.ROOT);
        WhereNow.Status s = "APP".equals(p) ? WhereNow.Status.ONLINE : WhereNow.parse(p);
        return Component.literal(WORDS.get(StatusLine.word(s)));
    }

    static String mapName(String map) {
        if (map == null || map.isEmpty()) return "";
        String key = "gui.pwpwarfare.map.name." + map;
        return I18n.exists(key) ? I18n.get(key) : map;
    }

    static String modeName(String mode) {
        if (mode == null || mode.isEmpty()) return "";
        String key = "pwp_core.mode." + mode;
        return I18n.exists(key) ? I18n.get(key) : mode;
    }

    private static String str(JsonObject o, String k) {
        return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : "";
    }

    private static int num(JsonObject o, String k) {
        try {
            return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsInt() : 0;
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
