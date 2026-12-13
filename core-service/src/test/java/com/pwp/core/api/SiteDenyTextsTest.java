package com.pwp.core.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * Тексты отказов «Сообщества» на сайте (волна 3Б) — копия ru_ru.json игры ({@code pwp_core.<область>.deny.<код>},
 * {@code pwp_core.chat.<код>}): поменяли текст в игре — пересобери {@code SOC_ERR} в {@code site/index.html}.
 */
class SiteDenyTextsTest {
    @Test
    void siteCopiesGameTexts() throws Exception {
        String html = Files.readString(Path.of("src/main/resources/site/index.html"), StandardCharsets.UTF_8);
        Matcher m = Pattern.compile("const SOC_ERR = (\\{.*?\\});").matcher(html);
        assertTrue(m.find(), "SOC_ERR в index.html");
        JsonObject site = JsonParser.parseString(m.group(1)).getAsJsonObject();
        JsonObject game = JsonParser.parseString(Files.readString(
                        Path.of("../pwp-core/src/main/resources/assets/pwp_core_client/lang/ru_ru.json"),
                        StandardCharsets.UTF_8))
                .getAsJsonObject();
        assertTrue(site.size() > 50);
        for (Map.Entry<String, com.google.gson.JsonElement> e : site.entrySet()) {
            String k = e.getKey();
            int dot = k.indexOf('.');
            String area = k.substring(0, dot), code = k.substring(dot + 1);
            String key = area.equals("chat") ? "pwp_core.chat." + code : "pwp_core." + area + ".deny." + code;
            assertTrue(game.has(key), "нет в игре: " + key);
            assertEquals(game.get(key).getAsString(), e.getValue().getAsString(), key);
        }
    }
}
