package com.pigeostudios.pwp.warfare.layout;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.pigeostudios.pwp.warfare.vehicles.Division;
import com.pigeostudios.pwp.warfare.vehicles.DivisionPlan;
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
import java.util.regex.Matcher;
import java.util.regex.Pattern;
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
            // обычные режимы не получают паттерн, закреплённый за ДРУГИМ режимом (свободные линии точек —
            // можно: как варианты слоя AAS в Squad; свой закреплённый — например, полный набор точек RAAS)
            Map<String, String> owned = new HashMap<>();
            for (var e : map.getAsJsonObject("modes").entrySet()) {
                JsonObject m = e.getValue().getAsJsonObject();
                if (m.has("pattern")) owned.put(m.get("pattern").getAsString().toLowerCase(), e.getKey());
            }
            JsonArray pats =
                    map.has("capturePointPatterns") ? map.getAsJsonArray("capturePointPatterns") : new JsonArray();
            for (String mode : List.of("aas", "raas")) {
                JsonObject r = matchRoot(map, mode);
                if (!r.has("capturePointPatternIndex")) continue;
                String name = pats.get(r.get("capturePointPatternIndex").getAsInt())
                        .getAsJsonObject()
                        .get("name")
                        .getAsString()
                        .toLowerCase();
                String owner = owned.get(name);
                assertTrue(
                        owner == null || owner.equalsIgnoreCase(mode),
                        cfg + " " + mode + " получил паттерн режима " + owner);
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
        // «Плацдарм» — с техникой: у каждой команды снабжение и лёгкая машина в своём мейне участка, на поверхности
        for (Team t : Team.values()) {
            List<String> roles = new ArrayList<>();
            for (MapLayout.VehicleSlot s : micro.vehicleSlots()) {
                if (s.team() != t) continue;
                roles.add(s.role());
                assertTrue(micro.mainOf(t).containsXZ(s.pos().x() + 0.5, s.pos().z() + 0.5), t + ": площадка в мейне");
                assertTrue(s.onSurface(), t + ": высота участка заранее неизвестна — площадка на поверхности");
            }
            assertTrue(roles.contains("SUPPLY"), t + ": снабжение " + roles);
            assertTrue(roles.size() >= 2 && roles.size() <= 3, t + ": 2–3 площадки " + roles);
        }

        MapLayout warmup = MapLayoutCodec.read(matchRoot(map, "warmup")).layout();
        assertEquals(1, warmup.points().size(), "разминка — одна точка");
        for (Team t : Team.values()) {
            double d = dist(warmup.points().get(0), warmup.mainOf(t));
            assertTrue(d >= 250 && d <= 400, t + ": разминка, от мейна до точки " + d);
        }
    }

    /**
     * «Стрельбище» на takmachka (docs/VEHICLE_GUIDE.md): площадок хватает на ВЕСЬ пул любой фракции
     * ({@code DivisionPlan.everything}), трасса и мишени из {@code modes.training.range} собираются, стоят в границе
     * участка и вне мейнов (в мейне огонь запрещён), трасса не заходит в коридор стрельбы.
     */
    @Test
    void takmachkaTrainingFitsWholePoolAndRange() throws IOException {
        Path cfg = MAPS.resolve("takmachka").resolve("map_config.json");
        Path factions = Path.of("..", "content", "factions");
        if (!Files.isRegularFile(cfg) || !Files.isDirectory(factions)) return;
        JsonObject map = read(cfg);
        MapLayout l = MapLayoutCodec.read(matchRoot(map, "training")).layout();
        JsonObject range =
                map.getAsJsonObject("modes").getAsJsonObject("training").getAsJsonObject("range");
        List<Path> dirs;
        try (Stream<Path> st = Files.list(factions)) {
            dirs = st.filter(Files::isDirectory).sorted().toList();
        }
        for (Team t : Team.values()) {
            List<DivisionPlan.Slot> slots = new ArrayList<>();
            for (MapLayout.VehicleSlot s : l.vehicleSlots()) {
                if (s.team() == t) slots.add(new DivisionPlan.Slot(s.role(), s.vehicleName()));
                if (s.team() == t) assertTrue(s.onSurface(), t + ": площадка на поверхности");
            }
            for (Path f : dirs) {
                Map<String, String> pool = pool(f);
                List<DivisionPlan.Pick> picks = DivisionPlan.assign(
                        slots, pool, DivisionPlan.everything(f.getFileName().toString(), pool, 10));
                java.util.Set<String> placed = new java.util.HashSet<>();
                for (DivisionPlan.Pick p : picks) if (p.vehicleName() != null) placed.add(p.vehicleName());
                assertEquals(pool.keySet(), placed, t + "/" + f.getFileName() + ": не вся техника на площадках");
            }
            MapLayout.TeamSpawn me = l.spawn(t);
            MapLayout.TeamSpawn enemy = l.spawn(t == Team.BLUE ? Team.RED : Team.BLUE);
            com.pigeostudios.pwp.warfare.training.RangeConfig.Team r =
                    com.pigeostudios.pwp.warfare.training.RangeConfig.forTeam(
                            range, t.name(), me.x(), me.z(), enemy.x(), enemy.z());
            assertTrue(range.has(t.name()), t + ": своя раскладка стрельбища");
            assertTrue(r.course().valid(), t + ": трасса");
            MapLayout.Border b = l.border();
            for (var g : r.course().gates()) {
                assertTrue(b.containsXZ(g.x(), g.z()), t + ": ворота вне границы " + g);
                for (Team o : Team.values()) assertFalse(l.mainOf(o).containsXZ(g.x(), g.z()), t + ": ворота в мейне");
                // коридор стрельбы — ±40 блоков от отрезков «рубеж → мишень» (и обоих концов движущейся)
                for (var s : r.targets()) {
                    assertTrue(
                            segDist(g.x(), g.z(), r.fireX(), r.fireZ(), s.x(), s.z()) >= 40,
                            t + ": ворота в коридоре стрельбы " + g);
                    assertTrue(
                            segDist(g.x(), g.z(), r.fireX(), r.fireZ(), s.x2(), s.z2()) >= 40,
                            t + ": ворота в коридоре стрельбы " + g);
                }
            }
            assertEquals(4, r.targets().size(), t + ": мишени");
            for (var s : r.targets()) {
                assertTrue(b.containsXZ(s.x(), s.z()), t + ": мишень вне границы " + s);
                for (Team o : Team.values()) assertFalse(l.mainOf(o).containsXZ(s.x(), s.z()), t + ": мишень в мейне");
            }
            assertFalse(l.mainOf(t).containsXZ(r.fireX(), r.fireZ()), t + ": линия огня в мейне — стрелять нельзя");
            assertTrue(b.containsXZ(r.fireX(), r.fireZ()), t + ": огневой рубеж вне границы");
            for (var s : r.targets())
                assertTrue(
                        Math.hypot(s.x() - r.fireX(), s.z() - r.fireZ()) <= 320,
                        t + ": мишень дальше 320 м — клиент её не нарисует " + s);
        }
    }

    /** Расстояние от точки до отрезка (коридор стрельбы). */
    private static double segDist(double px, double pz, double ax, double az, double bx, double bz) {
        double vx = bx - ax, vz = bz - az, len = vx * vx + vz * vz;
        double k = len == 0 ? 0 : Math.max(0, Math.min(1, ((px - ax) * vx + (pz - az) * vz) / len));
        return Math.hypot(px - ax - vx * k, pz - az - vz * k);
    }

    // ---------- техника во всех режимах (решение владельца 30.11.2026) ----------

    @Test
    void everyModeHasPadsForBothTeams() throws IOException {
        for (Path cfg : maps()) {
            JsonObject map = read(cfg);
            for (GameModes.Mode mode : GameModes.all()) {
                boolean declared =
                        map.has("modes") && map.getAsJsonObject("modes").has(mode.id());
                // optIn-режим, не объявленный картой, на ней не запускается
                if (mode.optIn() && !declared) continue;
                MapLayout l = MapLayoutCodec.read(matchRoot(map, mode.id())).layout();
                for (Team t : Team.values()) {
                    long pads =
                            l.vehicleSlots().stream().filter(s -> s.team() == t).count();
                    if (mode.vehicles()) assertTrue(pads >= 1, cfg + " " + mode.id() + " " + t + ": нет площадок");
                    else assertEquals(0, pads, cfg + " " + mode.id() + " " + t + ": режим без техники");
                }
            }
        }
    }

    /**
     * Разминка (1–5 игроков): пара лёгких машин на команду в своём мейне, без снабжения (ФОБ без грузовика —
     * {@code VehicleRegistry.teamHasLogistics}); граница участка вмещает мейны и точку с запасом, но не вся карта.
     */
    @Test
    void warmupHasFewLightPadsAndOwnBorder() throws IOException {
        for (Path cfg : maps()) {
            JsonObject map = read(cfg);
            if (!map.has("modes") || !map.getAsJsonObject("modes").has("warmup")) continue;
            MapLayout l = MapLayoutCodec.read(matchRoot(map, "warmup")).layout();
            for (Team t : Team.values()) {
                List<MapLayout.VehicleSlot> pads =
                        l.vehicleSlots().stream().filter(s -> s.team() == t).toList();
                assertTrue(pads.size() <= 4, cfg + " " + t + ": в разминке много техники");
                MapLayout.MainZoneDef main = l.mainOf(t);
                for (MapLayout.VehicleSlot s : pads) {
                    assertTrue(
                            java.util.Set.of("MRAP", "TRANSPORT").contains(s.role()),
                            cfg + " " + t + ": в разминке только лёгкие машины, а не " + s.role());
                    assertTrue(main.containsXZ(s.pos().x(), s.pos().z()), cfg + " " + t + ": площадка вне мейна " + s);
                }
            }
            MapLayout.Border b = l.border();
            assertNotNull(b, cfg + ": у разминки своя граница");
            assertTrue(b.complete());
            assertTrue(b.sizeBlocks() >= 800 && b.sizeBlocks() <= 1600, cfg + ": граница разминки " + b.sizeBlocks());
            for (Team t : Team.values()) {
                Box m = l.mainOf(t).box();
                assertTrue(b.containsXZ(m.minX() - 100, m.minZ() - 100), cfg + " " + t + ": мейн у края границы");
                assertTrue(b.containsXZ(m.maxX() + 100, m.maxZ() + 100), cfg + " " + t + ": мейн у края границы");
            }
            assertTrue(b.containsBox(l.points().get(0).box()), cfg + ": точка вне границы");
        }
    }

    /** Пул фракции из content/factions/<ф>/vehicles.toml: имя машины → категория (роль). */
    private static Map<String, String> pool(Path faction) throws IOException {
        Map<String, String> out = new HashMap<>();
        String toml = Files.readString(faction.resolve("vehicles.toml"), StandardCharsets.UTF_8);
        for (String block : toml.split("\\[\\[vehicle\\]\\]")) {
            Matcher name = Pattern.compile("(?m)^name\\s*=\\s*\"([^\"]+)\"").matcher(block);
            Matcher cat = Pattern.compile("(?m)^category\\s*=\\s*\"([^\"]*)\"").matcher(block);
            if (name.find() && cat.find()) out.put(name.group(1), cat.group(1));
        }
        return out;
    }

    /** Дивизия из content/factions/<ф>/divisions/<id>.toml (только то, что нужно раздаче). */
    private static Division division(Path toml) throws IOException {
        String s = Files.readString(toml, StandardCharsets.UTF_8);
        Matcher sizes = Pattern.compile("(?m)^map_sizes\\s*=\\s*\"([^\"]*)\"").matcher(s);
        java.util.Set<Division.MapSize> set = new java.util.HashSet<>();
        if (sizes.find()) {
            for (String x : sizes.group(1).split(",")) if (!x.isBlank()) set.add(Division.MapSize.valueOf(x.trim()));
        }
        List<Division.Entry> entries = new ArrayList<>();
        Matcher e = Pattern.compile(
                        "role\\s*=\\s*\"([^\"]+)\",\\s*vehicleName\\s*=\\s*\"([^\"]+)\",\\s*count\\s*=\\s*(\\d+)")
                .matcher(s);
        while (e.find()) entries.add(new Division.Entry(e.group(1), e.group(2), Integer.parseInt(e.group(3)), 0));
        String id = toml.getFileName().toString().replace(".toml", "");
        return new Division("", id, id, java.util.Set.of(), set, entries);
    }

    @Test
    void microPadsGetSupplyAndLightVehicleForEveryFaction() throws IOException {
        Path cfg = MAPS.resolve("takmachka").resolve("map_config.json");
        Path factions = Path.of("..", "content", "factions");
        if (!Files.isRegularFile(cfg) || !Files.isDirectory(factions)) return;
        MapLayout micro = MapLayoutCodec.read(matchRoot(read(cfg), "micro")).layout();
        List<DivisionPlan.Slot> slots = new ArrayList<>();
        for (MapLayout.VehicleSlot s : micro.vehicleSlots()) {
            if (s.team() == Team.BLUE) slots.add(new DivisionPlan.Slot(s.role(), s.vehicleName()));
        }
        List<Path> dirs;
        try (Stream<Path> st = Files.list(factions)) {
            dirs = st.filter(Files::isDirectory).sorted().toList();
        }
        assertEquals(8, dirs.size(), "8 фракций");
        for (Path f : dirs) {
            Map<String, String> pool = pool(f);
            List<Division> all = new ArrayList<>();
            try (Stream<Path> st = Files.list(f.resolve("divisions"))) {
                for (Path d : st.filter(p -> p.toString().endsWith(".toml")).toList()) all.add(division(d));
            }
            // какую дивизию выберет малый режим — любая из подходящих (выбор случайный): проверяем все
            List<Division> fitting = new ArrayList<>();
            for (Division d : all) {
                if (d.fits("micro", DivisionPlan.sizeFor("micro", Division.MapSize.LARGE))) fitting.add(d);
            }
            assertFalse(fitting.isEmpty(), f + ": нет дивизии для малой карты");
            for (Division d : fitting) {
                List<DivisionPlan.Pick> picks = DivisionPlan.assign(slots, pool, d);
                for (int i = 0; i < picks.size(); i++) {
                    assertNotNull(
                            picks.get(i).vehicleName(),
                            f.getFileName() + "/" + d.id() + ": пустая площадка " + slots.get(i));
                }
                assertTrue(
                        picks.stream().anyMatch(p -> "SUPPLY".equals(pool.get(p.vehicleName()))),
                        f.getFileName() + "/" + d.id() + ": нет снабжения");
            }
            // без дивизий (core недоступен) — прежний пул: тоже выходит машина на каждую площадку
            for (DivisionPlan.Pick p : DivisionPlan.assign(slots, pool, null)) {
                assertNotNull(p.vehicleName(), f.getFileName() + ": без дивизии площадка пустая");
            }
        }
    }
}
