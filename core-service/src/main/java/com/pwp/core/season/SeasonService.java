package com.pwp.core.season;

import io.javalin.Javalin;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.function.LongSupplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Праздничные сезоны лаунчера: календарь из {@code seasons.json} рядом с {@code config.json} (правка без перезапуска —
 * файл перечитывается, когда сменилось время изменения, не чаще раза в минуту), иначе — встроенный
 * {@code /seasons.json} из ресурсов core.
 *
 * <p>{@code GET /api/v1/public/season} — что идёт сейчас и что следующее, с {@code ETag} (повтор — 304 без тела).
 * Начало и конец сезона — событие SSE {@code season} (его шлёт {@code EventWatch} по {@link #activeId()}).
 */
public final class SeasonService {
    private static final Logger LOG = LoggerFactory.getLogger(SeasonService.class);
    public static final String PATH = "/api/v1/public/season";
    static final long RECHECK_MS = 60_000;

    private final Path file;
    private final LongSupplier clock;
    private volatile SeasonCalendar calendar = SeasonCalendar.empty();
    private long fileStamp = Long.MIN_VALUE;
    private long checkedAt = Long.MIN_VALUE;

    public SeasonService(Path file, LongSupplier clock) {
        this.file = file;
        this.clock = clock;
        reload(true);
    }

    public void register(Javalin app) {
        app.get(PATH, ctx -> {
            String json = SeasonCalendar.json(calendar().body(today()));
            String tag = SeasonCalendar.etag(json);
            ctx.header("ETag", tag);
            ctx.header("Cache-Control", "public, max-age=600");
            if (tag.equals(ctx.header("If-None-Match"))) {
                ctx.status(304);
                return;
            }
            ctx.contentType("application/json; charset=utf-8").result(json);
        });
    }

    /** Календарь, при надобности перечитанный с диска. */
    public SeasonCalendar calendar() {
        reload(false);
        return calendar;
    }

    public LocalDate today() {
        return LocalDate.ofInstant(Instant.ofEpochMilli(clock.getAsLong()), calendar.zone());
    }

    /** id идущего сезона или пустая строка — для события {@code season} и снимка {@code state}. */
    public String activeId() {
        return calendar().activeId(today());
    }

    synchronized void reload(boolean force) {
        long now = clock.getAsLong();
        if (!force && now - checkedAt < RECHECK_MS) return;
        checkedAt = now;
        try {
            if (file != null && Files.isRegularFile(file)) {
                long stamp = Files.getLastModifiedTime(file).toMillis();
                if (!force && stamp == fileStamp) return;
                fileStamp = stamp;
                calendar = SeasonCalendar.parse(Files.readString(file, StandardCharsets.UTF_8));
                LOG.info("Сезоны: {} из {}", calendar.size(), file);
                return;
            }
            if (fileStamp == -1L && !force) return; // встроенный уже загружен
            fileStamp = -1L;
            try (InputStream in = SeasonService.class.getResourceAsStream("/seasons.json")) {
                calendar = in == null ? SeasonCalendar.empty() : SeasonCalendar.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
            }
        } catch (IOException e) {
            LOG.warn("Сезоны: не прочитан {} — оставляю прежний календарь", file, e);
        }
    }
}
