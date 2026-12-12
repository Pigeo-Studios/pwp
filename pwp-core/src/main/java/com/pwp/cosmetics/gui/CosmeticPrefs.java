package com.pwp.cosmetics.gui;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Set;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.fml.loading.FMLPaths;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Личные отметки витрины косметики — «избранное» (★) в «Арсенале» и «Моём виде». Только у клиента:
 * {@code config/pwp_cosmetics.json} ({@code {"favorites": ["title_medic", …]}}); серверу они не нужны.
 */
@OnlyIn(Dist.CLIENT)
public final class CosmeticPrefs {
    private static final Logger LOG = LoggerFactory.getLogger(CosmeticPrefs.class);
    private static final String FILE = "pwp_cosmetics.json";
    private static final int MAX = 500;
    private static Set<String> favorites;

    private CosmeticPrefs() {}

    public static boolean favorite(String skinId) {
        return load().contains(skinId);
    }

    /** Поставить или снять ★; true — теперь в избранном. */
    public static boolean toggle(String skinId) {
        Set<String> f = load();
        boolean now = !f.remove(skinId) && f.size() < MAX && f.add(skinId);
        save();
        return now;
    }

    private static Set<String> load() {
        if (favorites != null) return favorites;
        favorites = new LinkedHashSet<>();
        Path p = FMLPaths.CONFIGDIR.get().resolve(FILE);
        if (!Files.isRegularFile(p)) return favorites;
        try {
            JsonObject o = JsonParser.parseString(Files.readString(p, StandardCharsets.UTF_8))
                    .getAsJsonObject();
            if (o.has("favorites") && o.get("favorites").isJsonArray()) {
                for (JsonElement e : o.getAsJsonArray("favorites")) {
                    if (e.isJsonPrimitive() && favorites.size() < MAX) favorites.add(e.getAsString());
                }
            }
        } catch (IOException | RuntimeException e) {
            LOG.warn("Избранное косметики не прочитано ({}) — начинаем с пустого", p, e);
        }
        return favorites;
    }

    private static void save() {
        JsonArray a = new JsonArray();
        for (String id : favorites) a.add(id);
        JsonObject o = new JsonObject();
        o.add("favorites", a);
        Path p = FMLPaths.CONFIGDIR.get().resolve(FILE);
        try {
            Files.writeString(p, o.toString(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            LOG.warn("Избранное косметики не сохранено ({})", p, e);
        }
    }
}
