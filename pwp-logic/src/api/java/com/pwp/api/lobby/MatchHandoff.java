package com.pwp.api.lobby;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Канал «лобби ↔ матч-сервер» (этап 5): файлы в папке матч-сервера {@code match_NN/}. Лобби и матч-сервер
 * всегда на одной машине (лобби само копирует шаблон и запускает процесс), а core-service на тест-стенде
 * может отсутствовать — поэтому основной канал файловый (как давний {@code stop.signal}), heartbeat в
 * core-service — только дублирующая телеметрия.
 *
 * <ul>
 *   <li>{@link #AWAIT_FLAG} — пишет лобби при предпрогреве: «настройки придут позже, фазу ожидания не начинай».
 *   <li>{@link #SETTINGS_FILE} — пишет лобби (атомарно tmp→move), когда голосования закончились: фракции,
 *       режим, тикеты, защитник, паттерн. Матч-сервер вливает их в свой map_config ({@link Settings#applyTo})
 *       — правило «map_config матча переписывает лобби» прежнее, меняется только момент.
 *   <li>{@link #STATUS_FILE} — пишет матч-сервер при изменении (и раз в 30 с): стадия, пререндер, применены ли настройки.
 *   <li>{@link #PARTIES_FILE} — пишет лобби при каждом изменении пати ({@code docs/SOCIAL_PLAN.md} §1): кто с кем и
 *       кто лидер ({@link PartyEntry}). Матч перечитывает файл, когда меняется его дата.
 *   <li>{@link #ONLINE_FILE} — пишет матч-сервер раз в 5 с: uuid игроков на сервере (лобби по нему видит, что
 *       участник пати «в матче», а не пропал).
 *   <li>{@link #ROSTER_FILE} — пишет лобби перед запуском турнирного матча ({@code docs/SOCIAL_PLAN.md} §3): составы
 *       обеих команд ({@link com.pwp.api.social.TournamentRoster}); матч пускает только их и судей.
 * </ul>
 */
public final class MatchHandoff {
    public static final String SETTINGS_FILE = "lobby_settings.json";
    public static final String AWAIT_FLAG = "lobby_await.flag";
    public static final String STATUS_FILE = "match_status.json";
    public static final String PARTIES_FILE = "lobby_parties.json";
    public static final String ONLINE_FILE = "match_online.json";
    public static final String ROSTER_FILE = "lobby_roster.json";

    /** Больше в файле не бывает (защита от битого/чужого файла). */
    public static final int MAX_PARTIES = 256;

    public static final int MAX_ONLINE = 512;
    private static final Pattern UUID = Pattern.compile("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");

    public static final int MAX_TICKETS = 100_000;
    private static final Pattern FACTION = Pattern.compile("[a-z0-9_]{1,32}");

    private MatchHandoff() {}

    /** Итог голосований лобби для одного матча. */
    public record Settings(
            String blueFaction,
            String redFaction,
            String mode,
            int blueTickets,
            int redTickets,
            boolean invasionDefenderIsRed,
            int patternIndex,
            com.pwp.api.match.layer.Layer layer) {

        /** Без слоя (старое лобби, админ-старт мимо слоёв): небо по умолчанию — день, ясно. */
        public Settings(
                String blueFaction,
                String redFaction,
                String mode,
                int blueTickets,
                int redTickets,
                boolean invasionDefenderIsRed,
                int patternIndex) {
            this(blueFaction, redFaction, mode, blueTickets, redTickets, invasionDefenderIsRed, patternIndex, null);
        }

        public boolean invasion() {
            return "invasion".equals(mode);
        }

        public JsonObject toJson() {
            JsonObject o = new JsonObject();
            o.addProperty("blueFaction", blueFaction);
            o.addProperty("redFaction", redFaction);
            o.addProperty("mode", mode);
            o.addProperty("blueTickets", blueTickets);
            o.addProperty("redTickets", redTickets);
            o.addProperty("invasionDefender", invasionDefenderIsRed ? "RED" : "BLUE");
            o.addProperty("patternIndex", patternIndex);
            if (layer != null)
                o.add(com.pwp.api.match.layer.Layers.KEY_ONE, com.pwp.api.match.layer.Layers.toJson(layer));
            return o;
        }

        /** Разбор с проверкой; null — файл битый (причины в {@code errors}). Без «тихих» дефолтов. */
        public static Settings fromJson(JsonObject o, List<String> errors) {
            if (o == null) {
                errors.add("not an object");
                return null;
            }
            String blue = str(o, "blueFaction");
            String red = str(o, "redFaction");
            String mode = str(o, "mode");
            String def = str(o, "invasionDefender");
            Integer bt = integer(o, "blueTickets");
            Integer rt = integer(o, "redTickets");
            Integer pi = integer(o, "patternIndex");
            int before = errors.size();
            if (blue == null || !FACTION.matcher(blue).matches()) errors.add("blueFaction");
            if (red == null || !FACTION.matcher(red).matches()) errors.add("redFaction");
            if (com.pwp.api.match.GameModes.byId(mode) == null) errors.add("mode");
            if (!"RED".equals(def) && !"BLUE".equals(def)) errors.add("invasionDefender");
            if (bt == null || bt < 0 || bt > MAX_TICKETS) errors.add("blueTickets");
            if (rt == null || rt < 0 || rt > MAX_TICKETS) errors.add("redTickets");
            if (pi == null || pi < -1) errors.add("patternIndex");
            // слой необязателен (старое лобби его не пишет); есть, но битый — файл битый, без «тихого» дня
            com.pwp.api.match.layer.Layer layer = null;
            JsonElement le = o.get(com.pwp.api.match.layer.Layers.KEY_ONE);
            if (le != null && !le.isJsonNull()) {
                layer = le.isJsonObject()
                        ? com.pwp.api.match.layer.Layers.fromJson(le.getAsJsonObject(), errors)
                        : null;
                if (layer == null && !le.isJsonObject()) errors.add("layer");
            }
            if (errors.size() != before) return null;
            return new Settings(blue, red, mode, bt, rt, "RED".equals(def), pi, layer);
        }

        /**
         * Влить в корень map_config матча (то же, что раньше делал кастомайзер лобби до запуска). Паттерн
         * вне массива {@code capturePointPatterns} не пишется (валидатор раскладки иначе ругнётся на индекс).
         */
        public void applyTo(JsonObject root) {
            JsonObject teams = obj(root, "teams");
            JsonObject b = obj(teams, "BLUE");
            JsonObject r = obj(teams, "RED");
            b.addProperty("faction", blueFaction);
            r.addProperty("faction", redFaction);
            b.addProperty("tickets", blueTickets);
            r.addProperty("tickets", redTickets);
            root.addProperty("mode", mode);
            root.addProperty(
                    "modeDisplayName", com.pwp.api.match.GameModes.orAas(mode).displayName());
            root.addProperty("invasionDefender", invasionDefenderIsRed ? "RED" : "BLUE");
            JsonElement patterns = root.get("capturePointPatterns");
            int count = patterns != null && patterns.isJsonArray()
                    ? patterns.getAsJsonArray().size()
                    : 0;
            if (patternIndex >= 0 && patternIndex < count) root.addProperty("capturePointPatternIndex", patternIndex);
            // слой матча (время, погода, ПНВ) — матч читает его из map_config (WarfareMod → LayerSkyService)
            if (layer != null)
                root.add(com.pwp.api.match.layer.Layers.KEY_ONE, com.pwp.api.match.layer.Layers.toJson(layer));
            else root.remove(com.pwp.api.match.layer.Layers.KEY_ONE);
        }
    }

    /** Стадия матч-сервера в {@link #STATUS_FILE}. */
    public enum Stage {
        /** Мир загружен, ждёт {@link #SETTINGS_FILE} (предпрогрев). */
        AWAITING_SETTINGS,
        /** Настройки применены, идёт фаза ожидания — можно переносить игроков. */
        READY,
        /** Файл настроек битый — лобби должно показать ошибку. */
        ERROR
    }

    /** Отчёт матч-сервера. {@code prerenderTotal == 0} — пререндер не идёт (или зона не задана). */
    public record Status(Stage stage, boolean settingsApplied, int prerenderDone, int prerenderTotal, String error) {
        public JsonObject toJson(long writtenAtMs) {
            JsonObject o = new JsonObject();
            o.addProperty("stage", stage.name());
            o.addProperty("settingsApplied", settingsApplied);
            o.addProperty("prerenderDone", prerenderDone);
            o.addProperty("prerenderTotal", prerenderTotal);
            if (error != null) o.addProperty("error", error);
            o.addProperty("writtenAt", writtenAtMs);
            return o;
        }

        /** null — не разобрать (файл пишется прямо сейчас/битый): лобби просто ждёт следующего чтения. */
        public static Status fromJson(JsonObject o) {
            if (o == null) return null;
            String st = str(o, "stage");
            Stage stage = null;
            if (st != null) {
                for (Stage s : Stage.values()) if (s.name().equals(st)) stage = s;
            }
            if (stage == null) return null;
            Integer done = integer(o, "prerenderDone");
            Integer total = integer(o, "prerenderTotal");
            JsonElement applied = o.get("settingsApplied");
            boolean ap = applied != null
                    && applied.isJsonPrimitive()
                    && applied.getAsJsonPrimitive().isBoolean()
                    && applied.getAsBoolean();
            int t = total == null ? 0 : Math.max(0, total);
            int d = done == null ? 0 : Math.max(0, Math.min(done, t));
            return new Status(stage, ap, d, t, str(o, "error"));
        }
    }

    /** Пати для матча: id, лидер и участники (uuid). */
    public record PartyEntry(int id, String leader, List<String> members) {
        public JsonObject toJson() {
            JsonObject o = new JsonObject();
            o.addProperty("id", id);
            o.addProperty("leader", leader);
            com.google.gson.JsonArray a = new com.google.gson.JsonArray();
            members.forEach(a::add);
            o.add("members", a);
            return o;
        }
    }

    public static JsonObject partiesToJson(List<PartyEntry> parties) {
        JsonObject o = new JsonObject();
        com.google.gson.JsonArray a = new com.google.gson.JsonArray();
        for (PartyEntry p : parties) a.add(p.toJson());
        o.add("parties", a);
        return o;
    }

    /**
     * Разбор файла пати. Битые записи пропускаются (лидер должен быть в составе, uuid — в нижнем регистре с
     * дефисами, не больше {@link com.pwp.api.social.PartyBook#MAX_SIZE}); игрок — только в одной пати (первой).
     */
    public static List<PartyEntry> partiesFromJson(JsonObject o) {
        List<PartyEntry> out = new java.util.ArrayList<>();
        if (o == null) return out;
        JsonElement arr = o.get("parties");
        if (arr == null || !arr.isJsonArray()) return out;
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (JsonElement e : arr.getAsJsonArray()) {
            if (out.size() >= MAX_PARTIES) break;
            if (!e.isJsonObject()) continue;
            JsonObject p = e.getAsJsonObject();
            Integer id = integer(p, "id");
            String leader = str(p, "leader");
            JsonElement ms = p.get("members");
            if (id == null || leader == null || ms == null || !ms.isJsonArray()) continue;
            List<String> members = new java.util.ArrayList<>();
            boolean bad = false;
            for (JsonElement m : ms.getAsJsonArray()) {
                String u = m.isJsonPrimitive() && m.getAsJsonPrimitive().isString() ? m.getAsString() : null;
                if (u == null || !UUID.matcher(u).matches() || seen.contains(u) || members.contains(u)) {
                    bad = true;
                    break;
                }
                members.add(u);
            }
            if (bad || members.isEmpty() || members.size() > com.pwp.api.social.PartyBook.MAX_SIZE) continue;
            if (!members.contains(leader)) continue;
            seen.addAll(members);
            out.add(new PartyEntry(id, leader, List.copyOf(members)));
        }
        return out;
    }

    public static JsonObject onlineToJson(java.util.Collection<String> uuids, long writtenAtMs) {
        JsonObject o = new JsonObject();
        com.google.gson.JsonArray a = new com.google.gson.JsonArray();
        uuids.forEach(a::add);
        o.add("online", a);
        o.addProperty("writtenAt", writtenAtMs);
        return o;
    }

    /** uuid онлайна матча; битое — пустой список. */
    public static List<String> onlineFromJson(JsonObject o) {
        List<String> out = new java.util.ArrayList<>();
        if (o == null) return out;
        JsonElement arr = o.get("online");
        if (arr == null || !arr.isJsonArray()) return out;
        for (JsonElement e : arr.getAsJsonArray()) {
            if (out.size() >= MAX_ONLINE) break;
            if (e.isJsonPrimitive()
                    && e.getAsJsonPrimitive().isString()
                    && UUID.matcher(e.getAsString()).matches()) out.add(e.getAsString());
        }
        return out;
    }

    /** Когда файл онлайна записан (мс), 0 — нет поля. */
    public static long onlineWrittenAt(JsonObject o) {
        if (o == null) return 0;
        JsonElement e = o.get("writtenAt");
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isNumber() ? e.getAsLong() : 0;
    }

    private static JsonObject obj(JsonObject parent, String key) {
        JsonElement e = parent.get(key);
        if (e != null && e.isJsonObject()) return e.getAsJsonObject();
        JsonObject o = new JsonObject();
        parent.add(key, o);
        return o;
    }

    private static String str(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isString() ? e.getAsString() : null;
    }

    private static Integer integer(JsonObject o, String key) {
        JsonElement e = o.get(key);
        if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber()) return null;
        double d = e.getAsDouble();
        if (d != Math.rint(d) || Math.abs(d) > Integer.MAX_VALUE) return null;
        return (int) d;
    }
}
