package com.pwp.core.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.pwp.api.social.StatusLine;
import com.pwp.api.social.StatusLine.Word;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * Слова статуса «где человек» (волна 3Б, M) — одна таблица {@code StatusLine.WORDS}; её копии слово в слово: lang игры
 * ×3, сайт ({@code STATUS_WORDS}) и лаунчер ({@code status.*} в {@code pwp-launcher/src/lib/strings.ts}, отдельный
 * репозиторий: нет рядом — проверка лаунчера пропускается).
 */
class StatusWordsTest {
    private static final List<String> GAME = List.of("ru_ru", "uk_ua", "en_us");

    @Test
    void gameLangMatchesTable() throws Exception {
        for (int i = 0; i < GAME.size(); i++) {
            JsonObject lang = JsonParser.parseString(Files.readString(
                            Path.of("../pwp-core/src/main/resources/assets/pwp_core_client/lang/" + GAME.get(i) + ".json"),
                            StandardCharsets.UTF_8))
                    .getAsJsonObject();
            for (Word w : Word.values()) {
                String key = StatusLine.langKey(w);
                assertTrue(lang.has(key), GAME.get(i) + ": нет " + key);
                assertEquals(StatusLine.WORDS.get(w).get(i), lang.get(key).getAsString(), GAME.get(i) + " " + key);
            }
        }
    }

    @Test
    void siteMatchesTable() throws Exception {
        String html = Files.readString(Path.of("src/main/resources/site/index.html"), StandardCharsets.UTF_8);
        Matcher m = Pattern.compile("const STATUS_WORDS = \\{([^}]*)}").matcher(html);
        assertTrue(m.find(), "на сайте нет STATUS_WORDS");
        String body = m.group(1);
        for (Word w : Word.values()) {
            Matcher v = Pattern.compile("\\b" + w.name() + ": '([^']*)'").matcher(body);
            assertTrue(v.find(), "сайт: нет " + w);
            assertEquals(StatusLine.WORDS.get(w).get(0), v.group(1), "сайт " + w);
        }
    }

    @Test
    void launcherMatchesTable() throws Exception {
        Path p = Path.of("../../pwp-launcher/src/lib/strings.ts");
        Assumptions.assumeTrue(Files.exists(p), "репозитория лаунчера рядом нет");
        String ts = Files.readString(p, StandardCharsets.UTF_8);
        String[] dicts = {"ruApp", "ukApp", "enApp"};
        for (int i = 0; i < dicts.length; i++) {
            int start = ts.indexOf("export const " + dicts[i] + ": Dict = {");
            assertTrue(start >= 0, "лаунчер: нет " + dicts[i]);
            int end = ts.indexOf("\n};", start);
            String dict = ts.substring(start, end);
            for (Word w : Word.values()) {
                String key = "status." + w.name().toLowerCase(Locale.ROOT);
                Matcher v = Pattern.compile("\"" + Pattern.quote(key) + "\": \"([^\"]*)\"").matcher(dict);
                assertTrue(v.find(), "лаунчер " + dicts[i] + ": нет " + key);
                String expected = StatusLine.WORDS.get(w).get(i).replaceFirst("%s", "{0}").replaceFirst("%s", "{1}");
                assertEquals(expected, v.group(1), "лаунчер " + dicts[i] + " " + key);
            }
        }
    }
}
