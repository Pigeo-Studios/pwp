package com.pwp.api.match.layer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class LayersTest {

    private static JsonObject map(String layersJson) {
        String s = "{\"name\":\"testmap\",\"modes\":{\"micro\":{\"pattern\":\"small\"},\"warmup\":{}},"
                + "\"capturePointPatterns\":[{\"name\":\"small\",\"points\":[]},{\"name\":\"v2\",\"points\":[]}]"
                + (layersJson == null ? "" : ",\"layers\":" + layersJson) + "}";
        return JsonParser.parseString(s).getAsJsonObject();
    }

    @Test
    void oldMapWithoutLayersGetsOneLayerPerVotableModeAndWarmup() {
        List<String> errors = new ArrayList<>();
        List<Layer> layers = Layers.parse(map(null), errors);
        assertTrue(errors.isEmpty(), errors.toString());
        List<String> ids = layers.stream().map(Layer::id).toList();
        assertEquals(
                List.of("testmap_aas", "testmap_invasion", "testmap_raas", "testmap_micro", "testmap_warmup"), ids);
        for (Layer l : layers) {
            assertEquals(LayerTime.DAY, l.time());
            assertEquals(LayerWeather.CLEAR, l.weather());
            assertFalse(l.special());
        }
    }

    @Test
    void fullLayerParsesAllFields() {
        List<String> errors = new ArrayList<>();
        List<Layer> layers = Layers.parse(
                map("[{\"id\":\"testmap_aas_night\",\"mode\":\"aas\",\"pattern\":\"v2\",\"time\":\"night\","
                        + "\"cycle\":\"slow\",\"weather\":\"storm\",\"fog\":120,\"nvg\":\"leaders\",\"minPlayers\":10,"
                        + "\"maxPlayers\":60,\"weight\":5,\"factions\":[\"usa\",\"russia\"],\"event\":\"Halloween\"}]"),
                errors);
        assertTrue(errors.isEmpty(), errors.toString());
        Layer l = layers.get(0);
        assertEquals("testmap", l.map());
        assertEquals("v2", l.pattern());
        assertEquals(LayerTime.NIGHT, l.time());
        assertTrue(l.cycle());
        assertEquals(LayerWeather.STORM, l.weather());
        assertEquals(120, l.fogDistance());
        assertEquals(Layer.Nvg.LEADERS, l.nvg());
        assertTrue(l.fixedSides());
        assertEquals("halloween", l.event());
        assertTrue(l.fitsOnline(10) && l.fitsOnline(60) && !l.fitsOnline(9) && !l.fitsOnline(61));
        // слой с layers, но без разминки — разминка добавлена (сидинг)
        assertTrue(layers.stream().anyMatch(Layer::warmup));
    }

    @Test
    void nightDefaultsToNvgForAllAndDayToNone() {
        List<Layer> layers = Layers.parse(
                map("[{\"id\":\"a\",\"mode\":\"aas\",\"time\":\"night\"},{\"id\":\"b\",\"mode\":\"aas\"}]"),
                new ArrayList<>());
        assertEquals(Layer.Nvg.ALL, layers.get(0).nvg());
        assertTrue(layers.get(0).nvgAvailable());
        assertEquals(Layer.Nvg.NONE, layers.get(1).nvg());
        assertFalse(layers.get(1).nvgAvailable());
    }

    @Test
    void errorsNameTheFieldAndSkipOnlyTheBadEntry() {
        List<String> errors = new ArrayList<>();
        List<Layer> layers = Layers.parse(
                map("[{\"id\":\"ok\",\"mode\":\"aas\"},"
                        + "{\"id\":\"BAD ID\",\"mode\":\"aas\"},"
                        + "{\"id\":\"t\",\"mode\":\"training\"},"
                        + "{\"id\":\"w\",\"mode\":\"aas\",\"time\":\"noon\",\"weather\":\"hail\"},"
                        + "{\"id\":\"p\",\"mode\":\"aas\",\"pattern\":\"nope\"},"
                        + "{\"id\":\"f\",\"mode\":\"aas\",\"fog\":5},"
                        + "{\"id\":\"ok\",\"mode\":\"raas\"},"
                        + "{\"id\":\"s\",\"mode\":\"aas\",\"factions\":[\"usa\"]}]"),
                errors);
        String all = String.join("\n", errors);
        assertTrue(all.contains("layers[1].id"), all);
        assertTrue(all.contains("layers[2].mode") && all.contains("не объявлен"), all);
        assertTrue(all.contains("layers[3].time") && all.contains("layers[3].weather"), all);
        assertTrue(all.contains("layers[4].pattern"), all);
        assertTrue(all.contains("layers[5].fog"), all);
        assertTrue(all.contains("layers[6].id: повтор"), all);
        assertTrue(all.contains("layers[7].factions"), all);
        assertEquals(
                List.of("ok", "testmap_warmup"), layers.stream().map(Layer::id).toList());
    }

    @Test
    void handoffRoundTripKeepsEverything() {
        Layer l = new Layer(
                "m_aas_night",
                "m",
                "aas",
                "v2",
                List.of("usa", "russia"),
                LayerTime.NIGHT,
                true,
                LayerWeather.FOG,
                90,
                Layer.Nvg.LEADERS,
                8,
                40,
                7,
                "halloween");
        List<String> errors = new ArrayList<>();
        Layer back = Layers.fromJson(Layers.toJson(l), errors);
        assertTrue(errors.isEmpty(), errors.toString());
        assertEquals(l, back);
    }

    @Test
    void currentLayerOfMatchConfig() {
        JsonObject root = new JsonObject();
        assertNull(Layers.current(root, new ArrayList<>()));
        root.add(Layers.KEY_ONE, Layers.toJson(Layer.basic("m_raas", "m", "raas")));
        Layer l = Layers.current(root, new ArrayList<>());
        assertNotNull(l);
        assertEquals("raas", l.mode());
    }

    /** Боевые карты репо: слои без ошибок, id уникальны на все карты, у каждой карты есть слой разминки и дня. */
    @Test
    void repoMapsHaveValidLayers() throws Exception {
        Path maps = Path.of("..", "maps");
        Set<String> ids = new HashSet<>();
        int count = 0;
        try (var dirs = Files.list(maps)) {
            for (Path d : dirs.toList()) {
                Path cfg = d.resolve("map_config.json");
                if (!Files.isRegularFile(cfg)) continue;
                count++;
                JsonObject root = JsonParser.parseString(Files.readString(cfg, StandardCharsets.UTF_8))
                        .getAsJsonObject();
                List<String> errors = new ArrayList<>();
                List<Layer> layers = Layers.parse(root, errors);
                assertTrue(errors.isEmpty(), d + ": " + errors);
                assertFalse(layers.isEmpty(), d.toString());
                for (Layer l : layers) assertTrue(ids.add(l.id()), "повтор id слоя " + l.id());
                assertTrue(layers.stream().anyMatch(l -> !l.special() && l.event() == null), d + ": нет дневного слоя");
            }
        }
        assertTrue(count > 0, "карт нет");
    }
}
