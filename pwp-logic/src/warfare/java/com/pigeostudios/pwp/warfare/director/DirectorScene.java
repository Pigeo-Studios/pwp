package com.pigeostudios.pwp.warfare.director;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;

/**
 * Сцена «Режиссёра»: расстановка (боты и машины на момент «Запомнить»), маршрут колонны, что делают наводчики и пехота
 * на «Мотор!», артналёт и погода. Файл — {@code pwp_director/<карта>/<имя>.json} в папке мира; формат — ручной JSON
 * (без отражения полей: релиз обфусцируется).
 */
public final class DirectorScene {
    /**
     * Где стоял бот, что держал и в какой машине сидел ({@code vehicle} — номер в {@link #vehicles}, −1 — пешком);
     * {@code inv} — его инвентарь (SNBT): «Сброс» возвращает и выданное «как у меня».
     */
    public record Actor(
            String name,
            String team,
            String kit,
            double x,
            double y,
            double z,
            float yaw,
            float pitch,
            int vehicle,
            int seat,
            String inv) {}

    /** Машина: сущность мира ({@code uuid}) и её NBT на случай, если её подбили — тогда «Сброс» ставит новую. */
    public record Vehicle(String uuid, String type, String nbt, double x, double y, double z, float yaw) {}

    public static final String GUNNER_OFF = "off";
    public static final String GUNNER_POINT = "point";
    public static final String GUNNER_ENEMY = "enemy";
    /** Навести на точку и молчать: огонь — только командой «огонь сейчас». */
    public static final String GUNNER_AIM = "aim";

    public String name = "";
    public final List<Actor> actors = new ArrayList<>();
    public final List<Vehicle> vehicles = new ArrayList<>();
    /** Точки маршрута {x, y, z}. */
    public final List<double[]> route = new ArrayList<>();
    /** Номера машин в колонне ({@link #vehicles}), первая — головная. */
    public final List<Integer> column = new ArrayList<>();

    public int speedKmh = 25;
    public int gap = 14;
    public String gunner = GUNNER_OFF;
    public double[] gunnerTarget;
    /** Куда идёт пехота на «Мотор!» (null — стоит). */
    public double[] infantryGoal;
    /** Огонь пехоты: id {@code BotFire}. */
    public String infantryFire = "off";
    /** Артналёт: точка и задержка от «Мотор!». */
    public double[] strike;

    public int strikeDelay = 5;
    public String time = "";
    public String weather = "";

    public boolean taken() {
        return !actors.isEmpty() || !vehicles.isEmpty();
    }

    public JsonObject toJson() {
        JsonObject o = new JsonObject();
        o.addProperty("version", 1);
        o.addProperty("name", name);
        JsonArray a = new JsonArray();
        for (Actor x : actors) {
            JsonObject j = new JsonObject();
            j.addProperty("name", x.name());
            j.addProperty("team", x.team());
            j.addProperty("kit", x.kit());
            j.add("pos", vec(new double[] {x.x(), x.y(), x.z()}));
            j.addProperty("yaw", x.yaw());
            j.addProperty("pitch", x.pitch());
            j.addProperty("vehicle", x.vehicle());
            j.addProperty("seat", x.seat());
            j.addProperty("inv", x.inv());
            a.add(j);
        }
        o.add("actors", a);
        JsonArray v = new JsonArray();
        for (Vehicle x : vehicles) {
            JsonObject j = new JsonObject();
            j.addProperty("uuid", x.uuid());
            j.addProperty("type", x.type());
            j.addProperty("nbt", x.nbt());
            j.add("pos", vec(new double[] {x.x(), x.y(), x.z()}));
            j.addProperty("yaw", x.yaw());
            v.add(j);
        }
        o.add("vehicles", v);
        JsonArray r = new JsonArray();
        for (double[] p : route) r.add(vec(p));
        o.add("route", r);
        JsonArray c = new JsonArray();
        for (int i : column) c.add(i);
        o.add("column", c);
        o.addProperty("speedKmh", speedKmh);
        o.addProperty("gap", gap);
        o.addProperty("gunner", gunner);
        if (gunnerTarget != null) o.add("gunnerTarget", vec(gunnerTarget));
        if (infantryGoal != null) o.add("infantryGoal", vec(infantryGoal));
        o.addProperty("infantryFire", infantryFire);
        if (strike != null) o.add("strike", vec(strike));
        o.addProperty("strikeDelay", strikeDelay);
        o.addProperty("time", time);
        o.addProperty("weather", weather);
        return o;
    }

    /** Битые поля пропускаются, а не роняют загрузку: сцену правили руками. */
    public static DirectorScene fromJson(JsonObject o) {
        DirectorScene s = new DirectorScene();
        s.name = str(o, "name", "");
        for (JsonElement e : arr(o, "actors")) {
            if (!e.isJsonObject()) continue;
            JsonObject j = e.getAsJsonObject();
            double[] p = vec(j.get("pos"));
            if (p == null) continue;
            s.actors.add(new Actor(
                    str(j, "name", ""),
                    str(j, "team", ""),
                    str(j, "kit", ""),
                    p[0],
                    p[1],
                    p[2],
                    (float) num(j, "yaw", 0),
                    (float) num(j, "pitch", 0),
                    (int) num(j, "vehicle", -1),
                    (int) num(j, "seat", -1),
                    str(j, "inv", "")));
        }
        for (JsonElement e : arr(o, "vehicles")) {
            if (!e.isJsonObject()) continue;
            JsonObject j = e.getAsJsonObject();
            double[] p = vec(j.get("pos"));
            if (p == null) continue;
            s.vehicles.add(
                    new Vehicle(str(j, "uuid", ""), str(j, "type", ""), str(j, "nbt", ""), p[0], p[1], p[2], (float)
                            num(j, "yaw", 0)));
        }
        for (JsonElement e : arr(o, "route")) {
            double[] p = vec(e);
            if (p != null) s.route.add(p);
        }
        for (JsonElement e : arr(o, "column")) {
            if (e.isJsonPrimitive() && e.getAsJsonPrimitive().isNumber()) {
                int i = e.getAsInt();
                if (i >= 0 && i < s.vehicles.size() && !s.column.contains(i)) s.column.add(i);
            }
        }
        s.speedKmh = (int) Math.max(3, Math.min(120, num(o, "speedKmh", 25)));
        s.gap = (int) Math.max(4, Math.min(60, num(o, "gap", 14)));
        s.gunner = str(o, "gunner", GUNNER_OFF);
        s.gunnerTarget = vec(o.get("gunnerTarget"));
        s.infantryGoal = vec(o.get("infantryGoal"));
        s.infantryFire = str(o, "infantryFire", "off");
        s.strike = vec(o.get("strike"));
        s.strikeDelay = (int) Math.max(0, Math.min(120, num(o, "strikeDelay", 5)));
        s.time = str(o, "time", "");
        s.weather = str(o, "weather", "");
        return s;
    }

    private static JsonArray vec(double[] p) {
        JsonArray a = new JsonArray();
        for (int i = 0; i < 3; i++) a.add(Math.round(p[i] * 100) / 100.0);
        return a;
    }

    private static double[] vec(JsonElement e) {
        if (e == null || !e.isJsonArray() || e.getAsJsonArray().size() != 3) return null;
        double[] p = new double[3];
        for (int i = 0; i < 3; i++) {
            JsonElement x = e.getAsJsonArray().get(i);
            if (!x.isJsonPrimitive() || !x.getAsJsonPrimitive().isNumber()) return null;
            p[i] = x.getAsDouble();
        }
        return p;
    }

    private static Iterable<JsonElement> arr(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonArray() ? e.getAsJsonArray() : new JsonArray();
    }

    private static String str(JsonObject o, String key, String def) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : def;
    }

    private static double num(JsonObject o, String key, double def) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isNumber() ? e.getAsDouble() : def;
    }
}
