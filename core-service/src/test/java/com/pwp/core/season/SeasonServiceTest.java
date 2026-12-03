package com.pwp.core.season;

import static org.junit.jupiter.api.Assertions.*;

import io.javalin.Javalin;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Файл рядом с config.json, перечитывание без перезапуска, ETag и 304 на настоящем Javalin. */
class SeasonServiceTest {
    static final ZoneId MSK = ZoneId.of("Europe/Moscow");
    final AtomicLong now = new AtomicLong(at(2026, 12, 31));
    Javalin app;

    static long at(int y, int m, int d) {
        return LocalDate.of(y, m, d).atTime(12, 0).atZone(MSK).toInstant().toEpochMilli();
    }

    @AfterEach
    void stop() {
        if (app != null) app.stop();
    }

    @Test
    void noFileFallsBackToBundled() {
        SeasonService s = new SeasonService(Path.of("definitely-missing-seasons.json"), now::get);
        assertEquals("newyear", s.activeId());
        now.set(at(2027, 3, 1));
        assertEquals("", s.activeId());
    }

    @Test
    void fileOverridesAndIsReloadedWhenChanged(@TempDir Path dir) throws Exception {
        Path f = dir.resolve("seasons.json");
        Files.writeString(f, "{\"seasons\":[{\"id\":\"party\",\"from\":\"12-30\",\"to\":\"12-31\",\"title\":{\"ru\":\"Пати\"}}]}", StandardCharsets.UTF_8);
        SeasonService s = new SeasonService(f, now::get);
        assertEquals("party", s.activeId());

        Files.writeString(f, "{\"seasons\":[]}", StandardCharsets.UTF_8);
        Files.setLastModifiedTime(f, FileTime.fromMillis(Files.getLastModifiedTime(f).toMillis() + 5000));
        assertEquals("party", s.activeId()); // рано: перечитываем не чаще раза в минуту
        now.addAndGet(SeasonService.RECHECK_MS);
        assertEquals("", s.activeId());
    }

    @Test
    void endpointAnswers304OnSameEtag() throws Exception {
        SeasonService s = new SeasonService(Path.of("definitely-missing-seasons.json"), now::get);
        app = Javalin.create(cfg -> cfg.showJavalinBanner = false);
        s.register(app);
        app.start(0);
        HttpClient http = HttpClient.newHttpClient();
        URI uri = URI.create("http://127.0.0.1:" + app.port() + SeasonService.PATH);
        HttpResponse<String> r = http.send(HttpRequest.newBuilder(uri).build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, r.statusCode());
        assertTrue(r.body().contains("\"id\":\"newyear\""), r.body());
        assertTrue(r.body().contains("С Новым годом"), "кириллица без экранирования");
        String tag = r.headers().firstValue("ETag").orElseThrow();

        HttpResponse<String> again = http.send(HttpRequest.newBuilder(uri).header("If-None-Match", tag).build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(304, again.statusCode());
        assertEquals("", again.body());

        now.set(at(2027, 2, 1)); // праздник кончился — другое тело, другой ETag
        HttpResponse<String> later = http.send(HttpRequest.newBuilder(uri).header("If-None-Match", tag).build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, later.statusCode());
        assertTrue(later.body().contains("\"active\":null"), later.body());
    }
}
