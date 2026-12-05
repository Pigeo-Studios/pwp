package com.pwp.api.social;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Турнирный матч на сервере ({@code docs/SOCIAL_PLAN.md} §3): какая пара сетки и кто за какую команду. Лобби пишет
 * файл {@link com.pwp.api.lobby.MatchHandoff#ROSTER_FILE} из ответа core {@code claim}; матч по нему пускает только
 * составы (и судей-модераторов), ставит игрока в его команду и сообщает итог. Команда A — синие, B — красные.
 */
public record TournamentRoster(long tournamentId, int match, String title, Side blue, Side red) {
    public static final String BLUE = "BLUE";
    public static final String RED = "RED";
    private static final Pattern UUID = Pattern.compile("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");

    /** Команда сетки: id в core, название, uuid состава (нижний регистр, с дефисами). */
    public record Side(long teamId, String name, List<String> players) {}

    /** Команда игрока на этом матче ({@link #BLUE}/{@link #RED}) или null — не в составах. */
    public String teamOf(String uuid) {
        String u = uuid == null ? "" : uuid.toLowerCase(Locale.ROOT);
        if (blue.players().contains(u)) return BLUE;
        if (red.players().contains(u)) return RED;
        return null;
    }

    /** id команды-победителя в core по итогу матча. */
    public long winnerId(boolean blueWon) {
        return blueWon ? blue.teamId() : red.teamId();
    }

    public JsonObject toJson() {
        JsonObject o = new JsonObject();
        o.addProperty("tournamentId", tournamentId);
        o.addProperty("match", match);
        o.addProperty("title", title);
        o.add("blue", side(blue));
        o.add("red", side(red));
        return o;
    }

    private static JsonObject side(Side s) {
        JsonObject o = new JsonObject();
        o.addProperty("id", s.teamId());
        o.addProperty("name", s.name());
        JsonArray a = new JsonArray();
        s.players().forEach(a::add);
        o.add("players", a);
        return o;
    }

    /**
     * Разбор файла лобби. null — битый: нет id, команды без игроков, игрок в обеих командах, больше {@link
     * TournamentRules#MAX_TEAM_SIZE} в составе.
     */
    public static TournamentRoster fromJson(JsonObject o) {
        if (o == null) return null;
        Long tid = num(o, "tournamentId");
        Long match = num(o, "match");
        Side blue = parseSide(o.get("blue"));
        Side red = parseSide(o.get("red"));
        if (tid == null || tid <= 0 || match == null || match < 0 || blue == null || red == null) return null;
        if (blue.teamId() == red.teamId()) return null;
        Set<String> seen = new HashSet<>(blue.players());
        for (String u : red.players()) if (seen.contains(u)) return null;
        String title = str(o, "title");
        return new TournamentRoster(tid, match.intValue(), title == null ? "" : title, blue, red);
    }

    /**
     * Из ответа core {@code /api/v1/tournaments/claim}: {@code a} — синие, {@code b} — красные, игроки — объекты
     * {uuid, name}. null — не разобрать.
     */
    public static TournamentRoster fromClaim(JsonObject d) {
        if (d == null) return null;
        JsonObject o = new JsonObject();
        o.add("tournamentId", d.get("tournamentId"));
        o.add("match", d.get("match"));
        o.add("title", d.get("title"));
        o.add("blue", claimSide(d.get("a")));
        o.add("red", claimSide(d.get("b")));
        return fromJson(o);
    }

    private static JsonElement claimSide(JsonElement e) {
        if (e == null || !e.isJsonObject()) return null;
        JsonObject s = e.getAsJsonObject();
        JsonObject out = new JsonObject();
        out.add("id", s.get("id"));
        out.add("name", s.get("name"));
        JsonArray players = new JsonArray();
        JsonElement arr = s.get("players");
        if (arr != null && arr.isJsonArray()) {
            for (JsonElement p : arr.getAsJsonArray()) {
                if (p.isJsonObject() && p.getAsJsonObject().has("uuid"))
                    players.add(p.getAsJsonObject().get("uuid"));
            }
        }
        out.add("players", players);
        return out;
    }

    private static Side parseSide(JsonElement e) {
        if (e == null || !e.isJsonObject()) return null;
        JsonObject s = e.getAsJsonObject();
        Long id = num(s, "id");
        String name = str(s, "name");
        JsonElement arr = s.get("players");
        if (id == null || id <= 0 || arr == null || !arr.isJsonArray()) return null;
        List<String> players = new ArrayList<>();
        for (JsonElement p : arr.getAsJsonArray()) {
            if (!p.isJsonPrimitive() || !p.getAsJsonPrimitive().isString()) return null;
            String u = p.getAsString().toLowerCase(Locale.ROOT);
            if (!UUID.matcher(u).matches() || players.contains(u)) return null;
            players.add(u);
        }
        if (players.isEmpty() || players.size() > TournamentRules.MAX_TEAM_SIZE) return null;
        return new Side(id, name == null ? "?" : name, List.copyOf(players));
    }

    private static String str(JsonObject o, String k) {
        JsonElement e = o.get(k);
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isString() ? e.getAsString() : null;
    }

    private static Long num(JsonObject o, String k) {
        JsonElement e = o.get(k);
        if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber()) return null;
        double d = e.getAsDouble();
        return d == Math.rint(d) ? (long) d : null;
    }
}
