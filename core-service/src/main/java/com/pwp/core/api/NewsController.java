package com.pwp.core.api;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.pwp.core.db.NewsRepository;
import com.pwp.core.model.ApiResponse;
import io.javalin.Javalin;
import io.javalin.http.BadRequestResponse;
import java.util.Set;

/**
 * Новости (этап 17b): одна лента для сайта, лаунчера и игры.
 *
 * <ul>
 *   <li>{@code GET /api/v1/public/news?limit=} — опубликованные, закреплённые сверху, без ключа;
 *   <li>{@code GET /api/v1/admin/news} — все (и скрытые) — веб-модерация;
 *   <li>{@code POST /api/v1/admin/news} — создать; {@code PUT /api/v1/admin/news/{id}} — изменить или скрыть
 *       ({@code published=false}). Удаления нет: скрытая новость остаётся в БД.
 *   <li>{@code notifyTg}/{@code notifyDiscord} (по умолчанию true) — боты разошлют новость в Telegram и Discord
 *       (bots/news_feed.py; публикует пульт PWP — tools/panel).
 *   <li>{@code publishAt} (мс, необязательно) — отложенная публикация: до этого времени новости нет в публичной
 *       ленте, боты разошлют её, когда она появится. Не дальше {@link #SCHEDULE_MAX_DAYS} дней вперёд.
 *   <li>{@code startsAt} (мс, только у {@code event}) — начало ивента: лаунчер предлагает «Напомнить за 15 мин».
 *       Не прислан — при правке не меняется; 0 — снять.
 * </ul>
 *
 * Права {@code /api/v1/admin/*} — общий {@code verifyAdmin} (CoreApplication). Тексты сайт выводит только через
 * {@code textContent}.
 */
public class NewsController {
    static final Set<String> TAGS = Set.of("news", "update", "event", "maintenance");
    static final int TITLE_MAX = 120;
    static final int BODY_MAX = 8000;
    static final int URL_MAX = 255;
    static final int SCHEDULE_MAX_DAYS = 90;

    public NewsController(Javalin app) {
        app.get("/api/v1/public/news", ctx -> {
            int limit = 20;
            try {
                limit = Math.max(1, Math.min(50, Integer.parseInt(ctx.queryParam("limit"))));
            } catch (NumberFormatException e) {
                // нет параметра — 20
            }
            ctx.json(ApiResponse.ok(NewsRepository.list(limit, false)));
        });

        app.get("/api/v1/admin/news", ctx -> ctx.json(ApiResponse.ok(NewsRepository.list(200, true))));

        app.post("/api/v1/admin/news", ctx -> {
            NewsRepository.News n = parse(body(ctx.body()));
            long id = NewsRepository.create(n, author(ctx));
            announce(id, n);
            ctx.json(ApiResponse.ok(id));
        });

        app.put("/api/v1/admin/news/{id}", ctx -> {
            long id;
            try {
                id = Long.parseLong(ctx.pathParam("id"));
            } catch (NumberFormatException e) {
                throw new BadRequestResponse("bad id");
            }
            NewsRepository.News n = parse(body(ctx.body()));
            if (!NewsRepository.update(id, n)) {
                ctx.status(404).json(ApiResponse.error("news not found"));
                return;
            }
            announce(id, n); // скрытую опубликовали — позовём; правку уже показанной склеит key
            ctx.json(ApiResponse.ok(id));
        });
    }

    /** Живое событие лаунчеру и сайту: тип по тегу (news|update|event|maintenance), id и заголовок. */
    static void announce(long id, NewsRepository.News n) {
        if (!n.published() || n.scheduled(System.currentTimeMillis())) return; // запланированную объявит появление в ленте
        java.util.Map<String, Object> p = new java.util.LinkedHashMap<>();
        p.put("id", id);
        p.put("tag", n.tag());
        p.put("title", n.title());
        if (!n.imageUrl().isEmpty()) p.put("image", true);
        if (n.startsAt() > 0) p.put("startsAt", n.startsAt());
        com.pwp.core.events.EventHub.INSTANCE.publish(n.tag().equals("update") ? "news" : n.tag(), "news:" + id, p);
    }

    private static JsonObject body(String s) {
        try {
            return JsonParser.parseString(s).getAsJsonObject();
        } catch (RuntimeException e) {
            throw new BadRequestResponse("bad json");
        }
    }

    private static String author(io.javalin.http.Context ctx) {
        Object who = ctx.attribute("adminName");
        return who == null ? "admin" : who.toString();
    }

    private static String str(JsonObject o, String k) {
        return o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsString().trim() : "";
    }

    /** Проверка ввода: заголовок и текст обязательны, тег из списка, картинка — только http(s). */
    static NewsRepository.News parse(JsonObject o) {
        String title = str(o, "title");
        String body = str(o, "body");
        String tag = str(o, "tag").isEmpty() ? "news" : str(o, "tag").toLowerCase(java.util.Locale.ROOT);
        String image = str(o, "imageUrl");
        if (title.isEmpty() || title.length() > TITLE_MAX) throw new BadRequestResponse("title: 1.." + TITLE_MAX);
        if (body.isEmpty() || body.length() > BODY_MAX) throw new BadRequestResponse("body: 1.." + BODY_MAX);
        if (!TAGS.contains(tag)) throw new BadRequestResponse("tag: " + TAGS);
        if (!image.isEmpty() && (image.length() > URL_MAX || !(image.startsWith("https://") || image.startsWith("http://")))) {
            throw new BadRequestResponse("imageUrl: http(s)://");
        }
        boolean pinned = o.has("pinned") && o.get("pinned").getAsBoolean();
        boolean published = !o.has("published") || o.get("published").getAsBoolean();
        // рассылка ботами (bots/news_feed.py): по умолчанию — да, снимается галочкой в пульте или модерации
        boolean notifyTg = !o.has("notifyTg") || o.get("notifyTg").getAsBoolean();
        boolean notifyDiscord = !o.has("notifyDiscord") || o.get("notifyDiscord").getAsBoolean();
        return new NewsRepository.News(title, body, tag, image, pinned, published, notifyTg, notifyDiscord,
                startsAt(o, tag), publishAt(o, System.currentTimeMillis()));
    }

    /** Самая поздняя дата ивента — 2100 год (защита от секунд вместо миллисекунд и мусора). */
    static final long STARTS_MAX = 4_102_444_800_000L;

    /** Начало ивента: только у тега event; нет поля — не менять ({@code KEEP}), 0 или null — снять. */
    static long startsAt(JsonObject o, String tag) {
        if (!o.has("startsAt")) return NewsRepository.KEEP;
        if (o.get("startsAt").isJsonNull() || !"event".equals(tag)) return 0;
        long v;
        try {
            v = o.get("startsAt").getAsLong();
        } catch (RuntimeException e) {
            throw new BadRequestResponse("startsAt: миллисекунды");
        }
        if (v == 0) return 0;
        if (v < 1_000_000_000_000L || v > STARTS_MAX) throw new BadRequestResponse("startsAt: миллисекунды");
        return v;
    }

    /** {@code publishAt}: нет, null или 0 — сразу; иначе мс эпохи не дальше {@link #SCHEDULE_MAX_DAYS} дней вперёд. */
    static Long publishAt(JsonObject o, long now) {
        if (!o.has("publishAt") || o.get("publishAt").isJsonNull()) return null;
        long at;
        try {
            at = o.get("publishAt").getAsLong();
        } catch (RuntimeException e) {
            throw new BadRequestResponse("publishAt: ms");
        }
        if (at < 0) throw new BadRequestResponse("publishAt: ms");
        if (at == 0) return null;
        if (at > now + SCHEDULE_MAX_DAYS * 86_400_000L) {
            throw new BadRequestResponse("publishAt: <= " + SCHEDULE_MAX_DAYS + " days");
        }
        return at;
    }
}
