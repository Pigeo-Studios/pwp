package com.pwp.lobby.maps;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.pwp.api.config.MapConfigLegacy;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class MapRegistry {

    private static final Logger log = LoggerFactory.getLogger(MapRegistry.class);
    private static final Gson GSON = new Gson();

    private static final Map<String, MapConfig> maps = new LinkedHashMap<>();
    private static String mapsDirectory = "../maps";
    private static final Set<String> LEGACY_WARNED = java.util.concurrent.ConcurrentHashMap.newKeySet();

    public static void configure(String dir) {
        mapsDirectory = dir;
    }

    public static void loadAll() {
        maps.clear();
        File dir = new File(mapsDirectory);
        if (!dir.exists() || !dir.isDirectory()) {
            log.warn("Maps directory not found: {} (resolved: {})", mapsDirectory, dir.getAbsolutePath());
            return;
        }

        File[] subdirs = dir.listFiles(File::isDirectory);
        if (subdirs == null || subdirs.length == 0) {
            log.warn("No map subdirectories found in {}", mapsDirectory);
            return;
        }

        for (File subdir : subdirs) {
            File configFile = new File(subdir, "map_config.json");
            if (!configFile.exists()) {
                log.debug("Skipping {}: no map_config.json", subdir.getName());
                continue;
            }
            try (InputStreamReader reader =
                    new InputStreamReader(new FileInputStream(configFile), StandardCharsets.UTF_8)) {
                JsonObject raw = GSON.fromJson(reader, JsonObject.class);
                warnLegacyKeys(raw, subdir.getName());
                MapConfig cfg = GSON.fromJson(raw, MapConfig.class);
                cfg.worldPath = subdir.getAbsolutePath();
                List<String> layerErrors = new ArrayList<>();
                // ночной режим отложен (NightShelf): ночные слои лежат в map_config, но в лобби их нет
                cfg.layers = com.pwp.api.match.layer.NightShelf.playable(
                        com.pwp.api.match.layer.Layers.parse(raw, layerErrors));
                for (String err : layerErrors) log.warn("map_config {}: слой пропущен — {}", subdir.getName(), err);
                if (cfg.name != null && !cfg.name.isEmpty()) {
                    maps.put(cfg.name, cfg);
                    log.info("Loaded map: {} ({}) from {}", cfg.displayName, cfg.name, subdir.getAbsolutePath());
                }
            } catch (Exception e) {
                log.warn("Failed to load map config from {}: {}", configFile.getPath(), e.getMessage());
            }
        }

        if (maps.isEmpty()) {
            log.warn("No valid maps found in {}", mapsDirectory);
        }
    }

    /** Устаревшие ключи map_config — WARN один раз на карту за запуск (loadAll зовётся повторно). */
    private static void warnLegacyKeys(JsonObject raw, String mapDir) {
        if (raw == null || !LEGACY_WARNED.add(mapDir)) return;
        Set<String> settingsKeys = raw.has("settings") && raw.get("settings").isJsonObject()
                ? raw.getAsJsonObject("settings").keySet()
                : Set.of();
        List<String> keys = MapConfigLegacy.ignoredKeys(raw.keySet(), settingsKeys);
        if (!keys.isEmpty()) log.warn(MapConfigLegacy.warning(mapDir, keys));
    }

    public static MapConfig get(String name) {
        return maps.get(name);
    }

    public static List<MapConfig> getAll() {
        return List.copyOf(maps.values());
    }

    /** Слои всех карт голосования (по порядку карт и слоёв в их map_config). */
    public static List<com.pwp.api.match.layer.Layer> votableLayers() {
        List<com.pwp.api.match.layer.Layer> out = new ArrayList<>();
        for (MapConfig m : getVotable()) out.addAll(m.layers);
        return out;
    }

    /** Слой по id среди карт голосования; null — нет. */
    public static com.pwp.api.match.layer.Layer layer(String id) {
        return com.pwp.api.match.layer.LayerPool.find(votableLayers(), id);
    }

    public static List<MapConfig> getVotable() {
        return maps.values().stream()
                .filter(m -> m.maxPlayers > 0 && m.minPlayers > 0)
                .collect(Collectors.toList());
    }
}
