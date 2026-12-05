package com.pwp.coreclient.social;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.pwp.coreclient.network.PacketHandler;
import com.pwp.coreclient.network.data.ClientDataResponses;
import com.pwp.coreclient.network.data.DataRequest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Клиентский кэш турниров: тип {@code tournaments} (список, моя команда, права судьи) и {@code tournamentView}
 * (сетка выбранного турнира). Сервер шлёт после действий; экран «Турниры» опрашивает сетку, пока открыт (сайт — раз
 * в 20 с, здесь так же). Превью кладёт фикстуры.
 */
@OnlyIn(Dist.CLIENT)
public final class ClientTournaments {
    private static final Logger LOG = LoggerFactory.getLogger(ClientTournaments.class);
    public static final String TYPE = "tournaments";
    public static final String VIEW_TYPE = "tournamentView";

    public record MyTeam(long id, String name, boolean captain, String code, List<String> players, boolean ready) {}

    public record MyMatch(int idx, String vs, boolean live) {}

    public record Tournament(
            long id,
            String title,
            String description,
            String status,
            String format,
            String kind,
            int teamSize,
            int maxTeams,
            String map,
            String mode,
            long startsAt,
            int teams,
            String champion,
            MyTeam myTeam,
            MyMatch myMatch,
            String registerDeny,
            boolean clanTeam) {
        public boolean clan() {
            return "clan".equals(kind);
        }

        public boolean open() {
            return "REGISTRATION".equals(status);
        }
    }

    public record State(
            boolean loaded, boolean error, List<Tournament> list, boolean judge, boolean admin, boolean lobby) {}

    public record Team(
            long id,
            String name,
            boolean clan,
            boolean ready,
            int seed,
            List<String> players,
            String captain,
            boolean mine) {}

    public record Match(
            int idx, String side, int round, int slot, long a, long b, long winner, String status, boolean bye) {
        public boolean playable() {
            return "READY".equals(status) || "LIVE".equals(status);
        }
    }

    public record Event(String kind, String text, long at) {}

    public record View(
            long id,
            String title,
            String status,
            List<Team> teams,
            List<Match> matches,
            Map<String, Integer> places,
            List<Event> events) {
        public Team team(long id) {
            for (Team t : teams) if (t.id() == id) return t;
            return null;
        }

        public String name(long id) {
            if (id == 0) return "—";
            Team t = team(id);
            return t == null ? "?" : t.name();
        }
    }

    public static final State EMPTY = new State(false, false, List.of(), false, false, true);

    private static volatile State state = EMPTY;
    private static volatile View view;
    private static volatile int version;
    private static boolean listening;

    private ClientTournaments() {}

    public static void init() {
        if (listening) return;
        listening = true;
        ClientDataResponses.listen((type, json) -> {
            if (!TYPE.equals(type) && !VIEW_TYPE.equals(type)) return;
            try {
                JsonObject o = JsonParser.parseString(json).getAsJsonObject();
                if (TYPE.equals(type)) {
                    State s = parse(o);
                    Minecraft.getInstance().execute(() -> set(s));
                } else {
                    View v = o.has("error") ? null : parseView(o);
                    Minecraft.getInstance().execute(() -> setView(v));
                }
            } catch (JsonParseException
                    | IllegalStateException
                    | UnsupportedOperationException
                    | NullPointerException e) {
                LOG.warn("Турниры: битый ответ {}", type, e);
            }
        });
    }

    public static State state() {
        return state;
    }

    public static View view() {
        return view;
    }

    public static int version() {
        return version;
    }

    public static void set(State s) {
        state = s;
        version++;
    }

    public static void setView(View v) {
        view = v;
        version++;
    }

    public static void request() {
        if (Minecraft.getInstance().getConnection() == null) return;
        PacketHandler.INSTANCE.sendToServer(new DataRequest(TYPE, ""));
    }

    public static void requestView(long id) {
        if (Minecraft.getInstance().getConnection() == null || id <= 0) return;
        JsonObject p = new JsonObject();
        p.addProperty("id", String.valueOf(id));
        PacketHandler.INSTANCE.sendToServer(new DataRequest(VIEW_TYPE, p.toString()));
    }

    // ───────────────────────────── разбор ─────────────────────────────

    static State parse(JsonObject o) {
        if (o.has("error")) return new State(false, true, List.of(), false, false, true);
        Map<Long, Tournament> mine = new LinkedHashMap<>();
        for (JsonElement e : arr(o, "tournaments")) {
            Tournament t = tournament(e.getAsJsonObject());
            mine.put(t.id(), t);
        }
        List<Tournament> list = new ArrayList<>();
        JsonArray all = arr(o, "all");
        if (all.size() > 0) {
            for (JsonElement e : all) {
                Tournament t = tournament(e.getAsJsonObject());
                list.add(mine.getOrDefault(t.id(), t));
            }
        } else {
            list.addAll(mine.values());
        }
        return new State(true, false, list, bool(o, "judge"), bool(o, "admin"), !o.has("lobby") || bool(o, "lobby"));
    }

    private static Tournament tournament(JsonObject o) {
        MyTeam my = null;
        if (o.has("myTeam") && o.get("myTeam").isJsonObject()) {
            JsonObject t = o.getAsJsonObject("myTeam");
            List<String> pl = new ArrayList<>();
            for (JsonElement e : arr(t, "players")) pl.add(e.getAsString());
            my = new MyTeam(num(t, "id"), str(t, "name"), bool(t, "captain"), str(t, "code"), pl, bool(t, "ready"));
        }
        MyMatch mm = null;
        if (o.has("myMatch") && o.get("myMatch").isJsonObject()) {
            JsonObject m = o.getAsJsonObject("myMatch");
            mm = new MyMatch((int) num(m, "idx"), str(m, "vs"), bool(m, "live"));
        }
        return new Tournament(
                num(o, "id"),
                str(o, "title"),
                str(o, "description"),
                str(o, "status"),
                str(o, "format"),
                str(o, "kind"),
                (int) num(o, "teamSize"),
                (int) num(o, "maxTeams"),
                str(o, "map"),
                str(o, "mode"),
                num(o, "startsAt"),
                (int) num(o, "teams"),
                str(o, "champion"),
                my,
                mm,
                str(o, "registerDeny"),
                bool(o, "clanTeam"));
    }

    static View parseView(JsonObject o) {
        List<Team> teams = new ArrayList<>();
        for (JsonElement e : arr(o, "teamList")) {
            JsonObject t = e.getAsJsonObject();
            List<String> pl = new ArrayList<>();
            for (JsonElement p : arr(t, "players")) pl.add(p.isJsonPrimitive() ? p.getAsString() : "?");
            teams.add(new Team(
                    num(t, "id"),
                    str(t, "name"),
                    bool(t, "clan"),
                    bool(t, "ready"),
                    (int) num(t, "seed"),
                    pl,
                    str(t, "captain"),
                    bool(t, "mine")));
        }
        List<Match> matches = new ArrayList<>();
        for (JsonElement e : arr(o, "matches")) {
            JsonObject m = e.getAsJsonObject();
            matches.add(new Match(
                    (int) num(m, "idx"),
                    str(m, "side"),
                    (int) num(m, "round"),
                    (int) num(m, "slot"),
                    num(m, "a"),
                    num(m, "b"),
                    num(m, "winner"),
                    str(m, "status"),
                    bool(m, "bye")));
        }
        Map<String, Integer> places = new HashMap<>();
        for (JsonElement e : arr(o, "places")) {
            JsonObject p = e.getAsJsonObject();
            places.put(str(p, "team"), (int) num(p, "place"));
        }
        List<Event> events = new ArrayList<>();
        for (JsonElement e : arr(o, "events")) {
            JsonObject ev = e.getAsJsonObject();
            events.add(new Event(str(ev, "kind"), str(ev, "text"), num(ev, "at")));
        }
        return new View(num(o, "id"), str(o, "title"), str(o, "status"), teams, matches, places, events);
    }

    private static JsonArray arr(JsonObject o, String k) {
        JsonElement e = o.get(k);
        return e != null && e.isJsonArray() ? e.getAsJsonArray() : new JsonArray();
    }

    private static String str(JsonObject o, String k) {
        JsonElement e = o.get(k);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : "";
    }

    private static long num(JsonObject o, String k) {
        JsonElement e = o.get(k);
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isNumber() ? e.getAsLong() : 0;
    }

    private static boolean bool(JsonObject o, String k) {
        JsonElement e = o.get(k);
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isBoolean() && e.getAsBoolean();
    }

    // ───────────────────────────── фикстуры превью ─────────────────────────────

    public static State fixture(boolean longNames, boolean judge) {
        String t1 = longNames ? "Осенний кубок кланов PWP — открытая лига" : "Осенний кубок кланов";
        MyTeam team = new MyTeam(11, "WOLF", true, "", List.of("PIGEO", "Пилот", "Медик_42", "Sapper", "Gunner"), true);
        List<Tournament> list = List.of(
                new Tournament(
                        1,
                        t1,
                        "Single elimination, 5×5, «Плацдарм»",
                        "RUNNING",
                        "single",
                        "clan",
                        5,
                        8,
                        "",
                        "micro",
                        System.currentTimeMillis(),
                        8,
                        "",
                        team,
                        new MyMatch(5, "RAVN", true),
                        "",
                        true),
                new Tournament(
                        2,
                        "Сборные: зимний",
                        "Двойное выбывание",
                        "REGISTRATION",
                        "double",
                        "open",
                        4,
                        16,
                        "",
                        "micro",
                        System.currentTimeMillis() + 86_400_000L,
                        5,
                        "",
                        null,
                        null,
                        "",
                        false),
                new Tournament(
                        3,
                        "Кубок октября",
                        "",
                        "FINISHED",
                        "single",
                        "clan",
                        5,
                        8,
                        "",
                        "micro",
                        System.currentTimeMillis() - 7 * 86_400_000L,
                        6,
                        "BEAR",
                        null,
                        null,
                        "closed",
                        false));
        return new State(true, false, list, judge, judge, true);
    }

    public static View fixtureView() {
        String[] names = {"WOLF", "RAVN", "BEAR", "FOX", "OWL", "LYNX", "HAWK", "ELK"};
        List<Team> teams = new ArrayList<>();
        for (int i = 0; i < names.length; i++) {
            teams.add(new Team(
                    11 + i,
                    names[i],
                    true,
                    true,
                    i + 1,
                    List.of("PIGEO", "Пилот", "Медик_42", "Sapper", "Gunner"),
                    "PIGEO",
                    i == 0));
        }
        // посев 1..8: пары (1,8) (4,5) (2,7) (3,6)
        List<Match> m = new ArrayList<>();
        m.add(new Match(0, "W", 1, 0, 11, 18, 11, "DONE", false));
        m.add(new Match(1, "W", 1, 1, 14, 15, 15, "DONE", false));
        m.add(new Match(2, "W", 1, 2, 12, 17, 12, "DONE", false));
        m.add(new Match(3, "W", 1, 3, 13, 16, 13, "DONE", false));
        m.add(new Match(4, "W", 2, 0, 11, 15, 11, "DONE", false));
        m.add(new Match(5, "W", 2, 1, 12, 13, -1, "LIVE", false));
        m.add(new Match(6, "W", 3, 0, 11, -1, -1, "WAITING", false));
        List<Event> ev = List.of(
                new Event("live", "RAVN — BEAR", System.currentTimeMillis() - 60_000),
                new Event("result", "WOLF > OWL", System.currentTimeMillis() - 1_800_000));
        return new View(1, "Осенний кубок кланов", "RUNNING", teams, m, Map.of(), ev);
    }
}
