package com.pigeostudios.pwp.warfare.layout;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.pwp.api.match.GameModes;
import com.pwp.api.match.ModePatterns;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class ModeLayoutTest {
    private static final Path MAPS = Path.of("..", "maps");

    private static final String BASE = "{\"name\":\"m\",\"mode\":\"%s\","
            + "\"teams\":{\"BLUE\":{\"faction\":\"usa\",\"tickets\":100,\"spawn\":{\"x\":-1000,\"y\":70,\"z\":0}},"
            + "\"RED\":{\"faction\":\"russia\",\"spawn\":{\"x\":1000,\"y\":70,\"z\":0}}},"
            + "\"mainZones\":[{\"team\":\"BLUE\",\"pos1\":{\"x\":-1050,\"y\":0,\"z\":-50},"
            + "\"pos2\":{\"x\":-950,\"y\":200,\"z\":50}}],"
            + "\"vehicleSpawners\":{\"BLUE\":[{\"role\":\"GROUND\",\"x\":-1000,\"y\":65,\"z\":10}]},"
            + "\"modes\":{\"invasion\":{\"attackerTickets\":300},\"micro\":{\"pattern\":\"micro\","
            + "\"mainZones\":[{\"team\":\"BLUE\",\"pos1\":{\"x\":-300,\"y\":0,\"z\":-40},"
            + "\"pos2\":{\"x\":-220,\"y\":200,\"z\":40}}],"
            + "\"spawns\":{\"BLUE\":{\"x\":-260,\"z\":0}}}}}";

    private static JsonObject root(String mode) {
        return JsonParser.parseString(String.format(BASE, mode)).getAsJsonObject();
    }

    @Test
    void mapLayoutUntouchedForOtherModes() {
        JsonObject aas = root("aas");
        assertFalse(ModeLayout.hasOwnLayout(aas));
        assertEquals(aas, ModeLayout.apply(aas));
        // раздел без ключей раскладки (Invasion: тикеты) — тоже не раскладка
        assertFalse(ModeLayout.hasOwnLayout(root("invasion")));
        assertEquals(root("invasion"), ModeLayout.apply(root("invasion")));
    }

    @Test
    void microReplacesMainsSpawnsAndDropsPads() {
        JsonObject src = root("micro");
        JsonObject before = src.deepCopy();
        assertTrue(ModeLayout.hasOwnLayout(src));
        JsonObject out = ModeLayout.apply(src);
        assertEquals(before, src, "исходный корень не меняется");
        MapLayout l = MapLayoutCodec.read(out).layout();
        assertEquals(1, l.mainZones().size());
        assertEquals(-260.0, l.mainZones().get(0).box().centerX());
        assertEquals(-260, l.spawn(Team.BLUE).x());
        assertNull(l.spawn(Team.BLUE).y(), "без y — спавн на поверхности");
        assertNull(l.spawn(Team.RED), "свои мейны без спавна RED — спавн выводится из мейна");
        assertTrue(l.vehicleSlots().isEmpty(), "площадки стояли в старых мейнах");
        // остальное корня (тикеты, фракции) — как было
        JsonObject blueTeam = out.getAsJsonObject("teams").getAsJsonObject("BLUE");
        assertEquals("usa", blueTeam.get("faction").getAsString());
        assertEquals(100, blueTeam.get("tickets").getAsInt());
    }

    @Test
    void ownPadsAndBoundsKept() {
        JsonObject src = root("micro");
        JsonObject micro = src.getAsJsonObject("modes").getAsJsonObject("micro");
        JsonObject vs = new JsonObject();
        vs.add("BLUE", JsonParser.parseString("[{\"role\":\"GROUND\",\"x\":-260,\"y\":65,\"z\":20}]"));
        micro.add("vehicleSpawners", vs);
        micro.add("mapBounds", JsonParser.parseString("{\"centerX\":0,\"centerZ\":0,\"sizeBlocks\":800}"));
        MapLayout l = MapLayoutCodec.read(ModeLayout.apply(src)).layout();
        assertEquals(1, l.vehicleSlots().size());
        assertEquals(-260, l.vehicleSlots().get(0).pos().x());
        assertEquals(800, l.border().sizeBlocks());
    }

    @Test
    void modeKeyCaseInsensitive() {
        JsonObject src = root("MICRO");
        assertNotNull(ModeLayout.section(src));
        assertTrue(ModeLayout.hasOwnLayout(src));
        assertNull(ModeLayout.section(new JsonObject()));
    }

    // ---------- боевые карты: каждый режим со своей раскладкой собирается без ошибок ----------

    /** Корень матча режима — так его соберёт лобби (паттерн режима) и матч-сервер (наложение). */
    private static JsonObject matchRoot(JsonObject map, String mode) {
        JsonObject r = map.deepCopy();
        r.addProperty("mode", mode);
        List<String> names = new ArrayList<>();
        JsonArray pats = r.has("capturePointPatterns") ? r.getAsJsonArray("capturePointPatterns") : new JsonArray();
        for (var p : pats) {
            JsonObject o = p.getAsJsonObject();
            names.add(o.has("name") ? o.get("name").getAsString() : null);
        }
        Map<String, String> modePatterns = new HashMap<>();
        if (r.has("modes")) {
            for (var e : r.getAsJsonObject("modes").entrySet()) {
                JsonObject m = e.getValue().getAsJsonObject();
                if (m.has("pattern"))
                    modePatterns.put(e.getKey(), m.get("pattern").getAsString());
            }
        }
        int idx = ModePatterns.choose(mode, names, modePatterns, new Random(0));
        if (idx >= 0) r.addProperty("capturePointPatternIndex", idx);
        return ModeLayout.apply(r);
    }

    private static List<Path> maps() throws IOException {
        if (!Files.isDirectory(MAPS)) return List.of();
        try (Stream<Path> s = Files.list(MAPS)) {
            return s.map(d -> d.resolve("map_config.json"))
                    .filter(Files::isRegularFile)
                    .toList();
        }
    }

    private static JsonObject read(Path cfg) throws IOException {
        return JsonParser.parseString(Files.readString(cfg, StandardCharsets.UTF_8))
                .getAsJsonObject();
    }

    private static double dist(MapLayout.CapturePointDef p, MapLayout.MainZoneDef m) {
        return Math.hypot(
                p.box().centerX() - m.box().centerX(),
                p.box().centerZ() - m.box().centerZ());
    }

    @Test
    void everyDeclaredModeLayoutIsValid() throws IOException {
        for (Path cfg : maps()) {
            JsonObject map = read(cfg);
            if (!map.has("modes")) continue;
            for (String mode : map.getAsJsonObject("modes").keySet()) {
                MapLayoutCodec.Parsed p = MapLayoutCodec.read(matchRoot(map, mode));
                assertTrue(p.issues().isEmpty(), cfg + " " + mode + ": " + p.issues());
                List<Issue> issues = LayoutValidator.validate(
                        LayoutDerive.resolve(p.layout()).layout());
                assertFalse(Issue.hasErrors(issues), cfg + " " + mode + ": " + issues);
            }
            // обычные режимы не получают закреплённые паттерны
            for (String mode : List.of("aas", "raas")) {
                JsonObject r = matchRoot(map, mode);
                assertFalse(r.has("capturePointPatternIndex"), cfg + " " + mode + " получил паттерн режима");
            }
        }
    }

    @Test
    void takmachkaMicroIsSmallAndWalkable() throws IOException {
        Path cfg = MAPS.resolve("takmachka").resolve("map_config.json");
        if (!Files.isRegularFile(cfg)) return;
        JsonObject map = read(cfg);
        assertTrue(GameModes.declared(map.getAsJsonObject("modes").keySet(), GameModes.MICRO));
        MapLayout micro = MapLayoutCodec.read(matchRoot(map, "micro")).layout();
        int n = micro.points().size();
        assertTrue(n >= 3 && n <= 5, "3–5 точек: " + n);
        for (Team t : Team.values()) {
            MapLayout.MainZoneDef main = micro.mainOf(t);
            double nearest = Double.MAX_VALUE;
            for (MapLayout.CapturePointDef p : micro.points()) nearest = Math.min(nearest, dist(p, main));
            assertTrue(nearest >= 250 && nearest <= 400, t + ": от мейна до ближней точки " + nearest);
            MapLayout.TeamSpawn sp = micro.spawn(t);
            assertTrue(sp != null && main.containsXZ(sp.x(), sp.z()), t + ": спавн в мейне");
        }
        // первая точка цепочки BLUE ближе к мейну BLUE
        MapLayout.CapturePointDef firstBlue = micro.points().stream()
                .filter(p -> p.bluePriority() == 1)
                .findFirst()
                .orElseThrow();
        assertTrue(dist(firstBlue, micro.mainOf(Team.BLUE)) < dist(firstBlue, micro.mainOf(Team.RED)));
        assertTrue(micro.vehicleSlots().isEmpty(), "в «Микро» техники нет — площадок тоже");

        MapLayout warmup = MapLayoutCodec.read(matchRoot(map, "warmup")).layout();
        assertEquals(1, warmup.points().size(), "разминка — одна точка");
        for (Team t : Team.values()) {
            double d = dist(warmup.points().get(0), warmup.mainOf(t));
            assertTrue(d >= 250 && d <= 400, t + ": разминка, от мейна до точки " + d);
        }
    }
}
