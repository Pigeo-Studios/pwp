package com.pwp.core.holiday;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.pwp.core.model.ApiResponse;
import io.javalin.Javalin;
import io.javalin.http.BadRequestResponse;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * API праздничных событий ({@code docs/HOLIDAY_EVENTS_PLAN.md} §4.1):
 *
 * <ul>
 *   <li>{@code GET  /api/v1/public/season} — сезон для лаунчера (формат {@code pwp-launcher/docs/SEASONS.md}, ETag) и
 *       сайта (без ключа, без данных игроков)
 *   <li>{@code GET  /api/v1/network/season} — то же + флаги боя и награды моментов (игровые серверы)
 *   <li>{@code GET  /api/v1/events/player/{uuid}} — валюта, магазин дня, рынок, дорожка, задания игрока
 *   <li>{@code POST /api/v1/events/buy} (только сервер) {uuid, skinId}
 *   <li>{@code POST /api/v1/events/moment} (только сервер) {eventId, momentId, uuids[]} — кто был в бою в момент
 *   <li>{@code GET  /api/v1/admin/events}, {@code GET|PUT /api/v1/admin/events/{id}} {kind, enabled, config},
 *       {@code POST /api/v1/admin/events/{id}/enabled} {enabled} — пульт владельца
 * </ul>
 */
public final class HolidayController {
    private static final Logger LOG = LoggerFactory.getLogger(HolidayController.class);
    static final Pattern UUID = Pattern.compile("[0-9a-fA-F-]{32,36}");
    static final Pattern ID = Pattern.compile("[a-z0-9_]{1,40}");
    static final int MAX_BODY = 256 * 1024;

    public HolidayController(Javalin app) {
        // формат лаунчера (active/next) + полное событие (event); ETag — повтор с If-None-Match получает 304 без тела
        app.get("/api/v1/public/season", ctx -> {
            String json = LauncherSeason.json(HolidayService.season(System.currentTimeMillis(), false));
            String tag = LauncherSeason.etag(json);
            ctx.header("ETag", tag);
            ctx.header("Cache-Control", "public, max-age=60");
            if (tag.equals(ctx.header("If-None-Match"))) {
                ctx.status(304);
                return;
            }
            ctx.contentType("application/json; charset=utf-8").result(json);
        });
        app.get("/api/v1/network/season", ctx -> ctx.json(ApiResponse.ok(HolidayService.season(System.currentTimeMillis(), true))));

        app.get("/api/v1/events/player/{uuid}", ctx -> {
            String uuid = uuid(ctx.pathParam("uuid"));
            ctx.json(ApiResponse.ok(HolidayService.playerState(uuid, System.currentTimeMillis())));
        });

        app.post("/api/v1/events/buy", ctx -> {
            JsonObject b = body(ctx.body());
            String uuid = uuid(str(b, "uuid"));
            String skin = str(b, "skinId");
            if (!ID.matcher(skin).matches()) throw new BadRequestResponse("bad skinId");
            HolidayService.Buy r = HolidayService.buy(uuid, skin, System.currentTimeMillis());
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("ok", r.error() == null);
            out.put("error", r.error());
            out.put("balance", r.balance());
            out.put("skinId", r.skinId());
            ctx.json(ApiResponse.ok(out));
        });

        app.post("/api/v1/events/moment", ctx -> {
            JsonObject b = body(ctx.body());
            String eventId = str(b, "eventId");
            String momentId = str(b, "momentId");
            if (!ID.matcher(eventId).matches() || momentId.isBlank() || momentId.length() > 64) {
                throw new BadRequestResponse("bad id");
            }
            List<String> uuids = new ArrayList<>();
            JsonElement arr = b.get("uuids");
            if (arr != null && arr.isJsonArray()) {
                for (JsonElement e : arr.getAsJsonArray()) {
                    if (e.isJsonPrimitive() && UUID.matcher(e.getAsString()).matches()) uuids.add(e.getAsString());
                }
            }
            int n = HolidayService.moment(eventId, momentId, uuids, System.currentTimeMillis());
            ctx.json(ApiResponse.ok(Map.of("granted", n)));
        });

        app.get("/api/v1/admin/events", ctx -> {
            List<Map<String, Object>> out = new ArrayList<>();
            long now = System.currentTimeMillis();
            for (HolidayRepository.EventRow r : HolidayRepository.all()) out.add(adminView(r, now));
            ctx.json(ApiResponse.ok(out));
        });

        app.get("/api/v1/admin/events/{id}", ctx -> {
            String id = ctx.pathParam("id");
            for (HolidayRepository.EventRow r : HolidayRepository.all()) {
                if (r.eventId.equals(id)) {
                    Map<String, Object> v = adminView(r, System.currentTimeMillis());
                    v.put("config", JsonParser.parseString(r.config));
                    ctx.json(ApiResponse.ok(v));
                    return;
                }
            }
            ctx.status(404).json(ApiResponse.error("event not found"));
        });

        app.put("/api/v1/admin/events/{id}", ctx -> {
            String id = ctx.pathParam("id");
            JsonObject b = body(ctx.body());
            String kind = str(b, "kind");
            boolean enabled = b.has("enabled") && b.get("enabled").isJsonPrimitive() && b.get("enabled").getAsBoolean();
            if (!b.has("config") || !b.get("config").isJsonObject()) throw new BadRequestResponse("no config");
            HolidayConfig cfg;
            try {
                cfg = HolidayService.GSON.fromJson(b.get("config"), HolidayConfig.class);
            } catch (RuntimeException e) {
                throw new BadRequestResponse("bad config");
            }
            String err = HolidayService.validate(id, kind, cfg);
            if (err != null) {
                ctx.status(400).json(ApiResponse.error(err));
                return;
            }
            HolidayRepository.upsert(id, kind, enabled, HolidayService.GSON.toJson(cfg), System.currentTimeMillis());
            HolidayService.invalidate();
            LOG.info("Праздники: событие {} сохранено (включено: {})", id, enabled);
            ctx.json(ApiResponse.ok(id));
        });

        app.post("/api/v1/admin/events/{id}/enabled", ctx -> {
            String id = ctx.pathParam("id");
            JsonObject b = body(ctx.body());
            boolean enabled = b.has("enabled") && b.get("enabled").isJsonPrimitive() && b.get("enabled").getAsBoolean();
            if (!HolidayRepository.setEnabled(id, enabled, System.currentTimeMillis())) {
                ctx.status(404).json(ApiResponse.error("event not found"));
                return;
            }
            HolidayService.invalidate();
            LOG.info("Праздники: событие {} {}", id, enabled ? "включено" : "выключено");
            ctx.json(ApiResponse.ok(id));
        });

        HolidayDefaults.seed(System.currentTimeMillis());
        startTicks();
    }

    /** Обмен остатка — раз в 10 минут (начало и конец праздника в SSE шлёт {@code EventWatch}). */
    private static void startTicks() {
        ScheduledExecutorService ex = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "pwp-holiday");
            t.setDaemon(true);
            return t;
        });
        ex.scheduleAtFixedRate(() -> safe(() -> HolidayService.exchangeTick(System.currentTimeMillis())), 2, 10, TimeUnit.MINUTES);
    }

    private static void safe(Runnable r) {
        try {
            r.run();
        } catch (RuntimeException e) {
            LOG.warn("Праздники: фоновая задача упала: {}", e.getMessage(), e);
        }
    }

    static Map<String, Object> adminView(HolidayRepository.EventRow r, long now) {
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("id", r.eventId);
        v.put("kind", r.kind);
        v.put("enabled", r.enabled);
        v.put("rev", r.rev);
        v.put("exchangedAt", r.exchangedAt);
        v.put("updatedAt", r.updatedAt);
        HolidayService.Event e = HolidayService.parse(r);
        v.put("valid", e != null);
        v.put("phase", e == null ? "off" : e.phase(now).id());
        return v;
    }

    private static JsonObject body(String raw) {
        if (raw == null || raw.length() > MAX_BODY) throw new BadRequestResponse("body too large");
        try {
            JsonElement e = JsonParser.parseString(raw);
            if (!e.isJsonObject()) throw new BadRequestResponse("body must be an object");
            return e.getAsJsonObject();
        } catch (RuntimeException e) {
            if (e instanceof BadRequestResponse bad) throw bad;
            throw new BadRequestResponse("bad json");
        }
    }

    private static String str(JsonObject b, String k) {
        JsonElement e = b.get(k);
        return e == null || !e.isJsonPrimitive() ? "" : e.getAsString().trim();
    }

    static String uuid(String s) {
        if (s == null || !UUID.matcher(s).matches()) throw new BadRequestResponse("bad uuid");
        return s;
    }
}
