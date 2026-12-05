package com.pigeostudios.pwp.warfare.training;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Раскладка «Стрельбища» по командам — блок {@code modes.training.range} в map_config (docs/VEHICLE_GUIDE.md):
 *
 * <pre>
 * "range": {
 *   "BLUE": {
 *     "course":  [{"x": 10, "z": -300, "r": 8}, …],          // ворота по порядку: старт … финиш
 *     "targets": [{"kind": "hull", "x": 0, "z": 0, "vehicle": "TANK", "yaw": 90},
 *                 {"kind": "moving", "x": 0, "z": 0, "x2": 60, "z2": 0, "speed": 4}]
 *   },
 *   "RED": { … }
 * }
 * </pre>
 *
 * Команды без трассы или мишеней получают их {@link #auto автоматически} — кольцо вокруг своего спавна и ряд
 * мишеней в сторону врага, так что режим работает и без тонкой раскладки.
 */
public final class RangeConfig {
    private RangeConfig() {}

    /** Кольцо трассы по умолчанию: радиус вокруг спавна, ворот, радиус ворот. */
    public static final double AUTO_RING_RADIUS = 110;

    public static final int AUTO_RING_GATES = 8;
    public static final double AUTO_GATE_RADIUS = 9;
    /** Линия огня по умолчанию — столько блоков от спавна к врагу (вне мейна: в мейне огонь запрещён). */
    public static final double AUTO_FIRE_LINE = 70;

    /** Раскладка команды. {@code fireX/fireZ} — точка, от которой считаются дальности (для подписи). */
    public record Team(RangeCourse course, List<RangeTargets.Spec> targets, double fireX, double fireZ) {}

    /**
     * Раскладка команды {@code team} из блока {@code range} (может быть null) с автодополнением: спавн своей команды
     * {@code (sx, sz)} и чужой {@code (ex, ez)}.
     */
    public static Team forTeam(JsonObject range, String team, double sx, double sz, double ex, double ez) {
        Team auto = auto(sx, sz, ex, ez);
        JsonObject t = teamObject(range, team);
        if (t == null) return auto;
        RangeCourse course = parseCourse(t.get("course"));
        List<RangeTargets.Spec> targets = parseTargets(t.get("targets"));
        double fx = num(t, "fireX", auto.fireX());
        double fz = num(t, "fireZ", auto.fireZ());
        return new Team(course.valid() ? course : auto.course(), targets.isEmpty() ? auto.targets() : targets, fx, fz);
    }

    /** Раскладка по умолчанию: кольцо вокруг спавна, ряд мишеней от линии огня в сторону врага. */
    public static Team auto(double sx, double sz, double ex, double ez) {
        double dx = ex - sx;
        double dz = ez - sz;
        double len = Math.hypot(dx, dz);
        if (len < 1) {
            dx = 1;
            dz = 0;
            len = 1;
        }
        double ux = dx / len;
        double uz = dz / len;
        // старт кольца — с тыла мейна (от врага), чтобы финиш не упирался в линию огня
        double back = Math.atan2(-uz, -ux);
        RangeCourse course = RangeCourse.ring(sx, sz, AUTO_RING_RADIUS, AUTO_RING_GATES, AUTO_GATE_RADIUS, back);
        double fx = sx + ux * AUTO_FIRE_LINE;
        double fz = sz + uz * AUTO_FIRE_LINE;
        return new Team(course, RangeTargets.lane(fx, fz, ux, uz), fx, fz);
    }

    static JsonObject teamObject(JsonObject range, String team) {
        if (range == null || team == null) return null;
        for (String k : range.keySet()) {
            if (k.equalsIgnoreCase(team) && range.get(k).isJsonObject()) return range.getAsJsonObject(k);
        }
        return null;
    }

    static RangeCourse parseCourse(JsonElement e) {
        List<RangeCourse.Gate> gates = new ArrayList<>();
        if (e != null && e.isJsonArray()) {
            for (JsonElement g : e.getAsJsonArray()) {
                if (!g.isJsonObject()) continue;
                JsonObject o = g.getAsJsonObject();
                if (!o.has("x") || !o.has("z")) continue;
                gates.add(new RangeCourse.Gate(num(o, "x", 0), num(o, "z", 0), num(o, "r", AUTO_GATE_RADIUS)));
            }
        }
        return new RangeCourse(gates.size() > RangeCourse.MAX_GATES ? gates.subList(0, RangeCourse.MAX_GATES) : gates);
    }

    static List<RangeTargets.Spec> parseTargets(JsonElement e) {
        List<RangeTargets.Spec> out = new ArrayList<>();
        if (e == null || !e.isJsonArray()) return out;
        JsonArray arr = e.getAsJsonArray();
        for (JsonElement t : arr) {
            if (!t.isJsonObject()) continue;
            JsonObject o = t.getAsJsonObject();
            if (!o.has("x") || !o.has("z")) continue;
            String kind = o.has("kind") ? o.get("kind").getAsString().trim().toLowerCase(Locale.ROOT) : "hull";
            double x = num(o, "x", 0);
            double z = num(o, "z", 0);
            if (kind.equals("moving")) {
                out.add(RangeTargets.Spec.moving(
                        x, z, num(o, "x2", x), num(o, "z2", z), num(o, "speed", RangeTargets.DEFAULT_SPEED)));
            } else {
                String vehicle = o.has("vehicle") ? o.get("vehicle").getAsString() : "";
                out.add(RangeTargets.Spec.hull(x, z, vehicle, (float) num(o, "yaw", 0)));
            }
            if (out.size() >= MAX_TARGETS) break;
        }
        return out;
    }

    /** Мишеней на команду — не больше (каждая — сущность в мире). */
    public static final int MAX_TARGETS = 16;

    private static double num(JsonObject o, String k, double def) {
        try {
            return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsDouble() : def;
        } catch (NumberFormatException | UnsupportedOperationException e) {
            return def;
        }
    }
}
