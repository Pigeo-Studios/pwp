package com.pwp.coreclient.settings;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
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
 * Вопросы «один раз» при первом запуске клиента ({@code config/pwp_first_run.json}: {@code {"asked":[id]}}).
 * Сейчас один — режим цветового зрения ({@code ColorVisionScreen}). Файл удалён — спросит снова.
 */
@OnlyIn(Dist.CLIENT)
public final class FirstRun {
    private static final Logger LOG = LoggerFactory.getLogger(FirstRun.class);
    private static final String FILE = "pwp_first_run.json";
    private static Set<String> asked;

    private FirstRun() {}

    public static synchronized boolean asked(String id) {
        return load().contains(id);
    }

    public static synchronized void markAsked(String id) {
        if (!load().add(id)) return;
        JsonArray arr = new JsonArray();
        for (String s : asked) arr.add(s);
        JsonObject root = new JsonObject();
        root.add("asked", arr);
        try {
            Files.writeString(path(), root.toString(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            LOG.warn("FirstRun: не записан {}", path(), e);
        }
    }

    private static Set<String> load() {
        if (asked != null) return asked;
        asked = new LinkedHashSet<>();
        Path p = path();
        if (!Files.isRegularFile(p)) return asked;
        try {
            JsonElement root = JsonParser.parseString(Files.readString(p, StandardCharsets.UTF_8));
            if (root.isJsonObject() && root.getAsJsonObject().has("asked")) {
                for (JsonElement e : root.getAsJsonObject().getAsJsonArray("asked")) asked.add(e.getAsString());
            }
        } catch (IOException | JsonParseException | IllegalStateException | ClassCastException e) {
            LOG.warn("FirstRun: не прочитан {} — спросим заново", p, e);
        }
        return asked;
    }

    private static Path path() {
        return FMLPaths.CONFIGDIR.get().resolve(FILE);
    }
}
