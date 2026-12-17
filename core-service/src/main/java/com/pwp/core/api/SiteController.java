package com.pwp.core.api;

import com.pwp.core.db.NewsRepository;
import com.pwp.core.db.PlayerRepository;
import com.pwp.core.db.SiteRepository;
import com.pwp.core.model.ApiResponse;
import com.pwp.core.model.Player;
import com.pwp.core.model.PlayerStats;
import io.javalin.Javalin;
import io.javalin.http.Context;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Страницы сайта сверх {@link PublicController} (docs/SITE_BOTS_PLAN.md): без ключа, только чтение, кэш 60 с, без uuid.
 *
 * <ul>
 *   <li>{@code GET /api/v1/public/leaders?days=7|30|0&by=score|kills|kd|wins|revives|captures&limit=} — топ за период
 *   <li>{@code GET /api/v1/public/matches?limit=} — последние матчи (история)
 *   <li>{@code GET /api/v1/public/match/{id}} — страница матча: итог, составы, лучший боец
 *   <li>{@code GET /api/v1/public/guides[?q=]} — оглавление гайдов ({@code guide/*.md}), с {@code q} — поиск по тексту
 *   <li>{@code GET /api/v1/public/guide/{id}} — текст гайда (разметка Discord; сайт рисует её DOM-ом)
 *   <li>{@code GET /p/{ник}}, {@code /m/{id}}, {@code /n/{id}} — превью для мессенджеров (Open Graph) → страница сайта
 * </ul>
 */
public class SiteController {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(SiteController.class);
    /** Имя картинки оформления: без путей и точек сверх расширения — никакого выхода из /site/img. */
    private static final java.util.regex.Pattern SITE_IMG = java.util.regex.Pattern.compile("[a-z0-9_]{1,40}\\.(webp|jpg|png)");
    static final PublicStats.Cached CACHE = new PublicStats.Cached(PublicStats.TTL_MS, System::currentTimeMillis);
    /** Гайды из jar: {@code guides/index.txt} + файлы (кладёт processResources из {@code ../guide}). */
    private static volatile Map<String, String> guides;

    public SiteController(Javalin app) {
        app.get("/api/v1/public/leaders", ctx -> {
            String by = ctx.queryParam("by");
            if (by == null || !SitePages.LEADER_BY.contains(by)) by = "score";
            String d = ctx.queryParam("days");
            int days = "7".equals(d) ? 7 : "30".equals(d) ? 30 : 0;
            int limit = Params.intParam(ctx, "limit", 25, 1, 100);
            final String key = by;
            List<Map<String, Object>> out = CACHE.get("leaders:" + days + ":" + by + ":" + limit, () -> {
                try {
                    long since = 0;
                    String sinceDate = null;
                    if (days > 0) {
                        java.time.LocalDate from = java.time.LocalDate.now(PublicStats.MSK).minusDays(days);
                        since = from.atStartOfDay(PublicStats.MSK).toInstant().toEpochMilli();
                        sinceDate = from.toString();
                    }
                    return SitePages.leaders(SiteRepository.leaderRows(since, sinceDate), key, limit);
                } catch (Exception e) {
                    LOG.warn("Топ за период не посчитан", e);
                    return null;
                }
            });
            if (out == null) {
                ctx.status(503).json(ApiResponse.error("leaders unavailable"));
                return;
            }
            ctx.json(ApiResponse.ok(out));
        });

        app.get("/api/v1/public/matches", ctx -> {
            int limit = Params.intParam(ctx, "limit", 20, 1, 50);
            List<Map<String, Object>> out = CACHE.get("matches:" + limit, () -> {
                try {
                    return SiteRepository.recent(limit);
                } catch (Exception e) {
                    LOG.warn("История матчей не прочитана", e);
                    return null;
                }
            });
            if (out == null) {
                ctx.status(503).json(ApiResponse.error("matches unavailable"));
                return;
            }
            ctx.json(ApiResponse.ok(out));
        });

        app.get("/api/v1/public/match/{id}", ctx -> {
            long id = Params.longOr(ctx.pathParam("id"), -1);
            Map<String, Object> m = id <= 0 ? null : loadMatch(id);
            if (m == null) {
                ctx.status(404).json(ApiResponse.error("match not found"));
                return;
            }
            ctx.json(ApiResponse.ok(m));
        });

        app.get("/api/v1/public/guides", ctx -> {
            String q = ctx.queryParam("q");
            if (q != null && q.length() > 40) q = q.substring(0, 40);
            ctx.json(ApiResponse.ok(guideList(guides(), q)));
        });

        app.get("/api/v1/public/guide/{id}", ctx -> {
            String id = ctx.pathParam("id");
            String text = SitePages.guideId(id) ? guides().get(id) : null;
            if (text == null) {
                ctx.status(404).json(ApiResponse.error("guide not found"));
                return;
            }
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", id);
            m.put("title", SitePages.guideTitle(id, text));
            m.put("text", text);
            ctx.json(ApiResponse.ok(m));
        });

        // аватарка-нашивка (волна 3) — сайту и лаунчеру; PNG кладёт сборка из текстур мода (build.gradle), имя —
        // только из списка значков CosmeticRules.PATCH_ICONS
        app.get("/patch/{file}", ctx -> {
            String file = ctx.pathParam("file");
            String icon = file.endsWith(".png") ? file.substring(0, file.length() - 4) : "";
            if (!com.pwp.api.cosmetics.CosmeticRules.PATCH_ICONS.contains(icon)) {
                ctx.status(404).result("not found");
                return;
            }
            try (java.io.InputStream in = SiteController.class.getResourceAsStream("/site/patch/" + icon + ".png")) {
                if (in == null) {
                    ctx.status(404).result("not found");
                    return;
                }
                ctx.header("Cache-Control", "public, max-age=86400");
                ctx.header("X-Content-Type-Options", "nosniff");
                ctx.contentType("image/png").result(in.readAllBytes());
            }
        });

        // атлас гербов кланов — тот же, что у игры (ячейки 32 px: ряд 0 — формы, 1 — обводка, 2–5 — символы)
        app.get("/clan-emblems.png", ctx -> {
            try (java.io.InputStream in = SiteController.class.getResourceAsStream("/site/clan_emblems.png")) {
                if (in == null) {
                    ctx.status(404).result("not found");
                    return;
                }
                ctx.header("Cache-Control", "public, max-age=86400");
                ctx.header("X-Content-Type-Options", "nosniff");
                ctx.contentType("image/png").result(in.readAllBytes());
            }
        });

        // картинки оформления сайта (главная, плитки, шапки страниц) — из ресурсов /site/img, имя — только [a-z0-9_]
        app.get("/img/{file}", ctx -> {
            String file = ctx.pathParam("file");
            if (!SITE_IMG.matcher(file).matches()) {
                ctx.status(404).result("not found");
                return;
            }
            try (java.io.InputStream in = SiteController.class.getResourceAsStream("/site/img/" + file)) {
                if (in == null) {
                    ctx.status(404).result("not found");
                    return;
                }
                ctx.header("Cache-Control", "public, max-age=604800");
                ctx.header("X-Content-Type-Options", "nosniff");
                ctx.contentType(file.endsWith(".webp") ? "image/webp" : file.endsWith(".png") ? "image/png" : "image/jpeg")
                        .result(in.readAllBytes());
            }
        });

        if (com.pwp.core.CoreApplication.config.site == null || com.pwp.core.CoreApplication.config.site.enabled) {
            app.get("/p/{nick}", SiteController::sharePlayer);
            app.get("/m/{id}", SiteController::shareMatch);
            app.get("/n/{id}", SiteController::shareNews);
            app.get("/robots.txt", ctx -> ctx.header("Cache-Control", "public, max-age=86400")
                    .contentType("text/plain; charset=utf-8").result(SitePages.robots(base(ctx))));
            app.get("/sitemap.xml", ctx -> ctx.header("Cache-Control", "public, max-age=86400")
                    .contentType("application/xml; charset=utf-8").result(SitePages.sitemap(base(ctx))));
        }
    }

    // ───────────────────────── матч ─────────────────────────

    private static Map<String, Object> loadMatch(long id) {
        return CACHE.get("match:" + id, () -> {
            try {
                return SiteRepository.match(id);
            } catch (Exception e) {
                LOG.warn("Матч {} не прочитан", id, e);
                return null;
            }
        });
    }

    // ───────────────────────── гайды ─────────────────────────

    static Map<String, String> guides() {
        Map<String, String> g = guides;
        if (g != null) return g;
        Map<String, String> out = new LinkedHashMap<>();
        String index = resource("/guides/index.txt");
        if (index != null) {
            for (String name : index.split("\\R")) {
                String id = name.trim().replaceFirst("\\.md$", "");
                if (!SitePages.guideId(id)) continue;
                String text = resource("/guides/" + id + ".md");
                if (text != null) out.put(id, text);
            }
        }
        guides = out;
        return out;
    }

    /** Оглавление: id, заголовок, группа, разделы; с {@code q} — только найденные, с отрывком. */
    static List<Map<String, Object>> guideList(Map<String, String> all, String q) {
        List<Map<String, Object>> out = new ArrayList<>();
        boolean search = q != null && !q.isBlank();
        for (Map.Entry<String, String> e : all.entrySet()) {
            String snippet = null;
            if (search) {
                snippet = SitePages.snippet(SitePages.plain(e.getValue()), q, 70);
                if (snippet == null) continue;
            }
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", e.getKey());
            m.put("title", SitePages.guideTitle(e.getKey(), e.getValue()));
            m.put("group", SitePages.guideGroup(e.getKey()));
            m.put("sections", SitePages.guideHeadings(e.getValue()));
            if (snippet != null) m.put("snippet", snippet);
            out.add(m);
        }
        return out;
    }

    private static String resource(String path) {
        try (InputStream in = SiteController.class.getResourceAsStream(path)) {
            return in == null ? null : new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (java.io.IOException e) {
            LOG.warn("Ресурс {} не прочитан", path, e);
            return null;
        }
    }

    // ───────────────────────── превью ─────────────────────────

    private static String base(Context ctx) {
        com.pwp.core.CoreApplication.SiteConfig s = com.pwp.core.CoreApplication.config.site;
        String proto = ctx.header("X-Forwarded-Proto");
        return SitePages.base(s == null ? "" : s.url, proto != null ? proto : ctx.scheme(), ctx.header("Host"));
    }

    private static void html(Context ctx, String body) {
        ctx.header("X-Content-Type-Options", "nosniff");
        ctx.header("Content-Security-Policy", "default-src 'none'; style-src 'unsafe-inline'; frame-ancestors 'none'");
        ctx.header("Cache-Control", "public, max-age=300");
        ctx.contentType("text/html; charset=utf-8").result(body);
    }

    private static void sharePlayer(Context ctx) {
        String nick = ctx.pathParam("nick");
        String title = "Профиль игрока — PWP";
        String desc = "Squad в Minecraft: уровень, бои и задания недели игрока.";
        String target = "/#player";
        if (nick.matches("[A-Za-z0-9_]{1,16}")) {
            target = "/#player/" + nick;
            Map<String, Object> p = CACHE.get("share:p:" + nick.toLowerCase(java.util.Locale.ROOT), () -> playerCard(nick));
            if (p != null) {
                title = p.get("nickname") + " — профиль PWP";
                desc = String.valueOf(p.get("desc"));
            }
        }
        html(ctx, SitePages.shareHtml(base(ctx), "/p/" + (target.startsWith("/#player/") ? nick : ""), target, title, desc));
    }

    private static Map<String, Object> playerCard(String nick) {
        try {
            Player p = CommunityController.byNickname(nick);
            if (p == null) return null;
            PlayerStats s = PlayerRepository.getStats(p.uuid);
            if (s == null) s = new PlayerStats();
            com.pwp.core.db.XpRepository.XpData xp = com.pwp.core.db.XpRepository.get(p.uuid);
            int level = xp == null ? com.pwp.api.progress.LevelCurve.FIRST_LEVEL : xp.level;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("nickname", p.nickname);
            // превью видят все (мессенджеры): закрытый профиль (Privacy.PROFILE не «все») — без цифр боёв
            if (com.pwp.core.db.PrivacyRepository.get(p.uuid).get(com.pwp.api.social.Privacy.Field.PROFILE)
                    != com.pwp.api.social.Privacy.Audience.ALL) {
                m.put("desc", "Уровень " + level + ". Подробности профиля игрок скрыл. Squad в Minecraft.");
                return m;
            }
            m.put("desc", "Уровень " + level + " · боёв " + s.matchesPlayed + " · побед " + s.wins + " · K/D "
                    + SitePages.kd(s.kills, s.deaths) + " · подъёмов " + s.revives + ". Squad в Minecraft.");
            return m;
        } catch (Exception e) {
            LOG.warn("Превью профиля {} не собрано", nick, e);
            return null;
        }
    }

    private static void shareMatch(Context ctx) {
        long id = Params.longOr(ctx.pathParam("id"), -1);
        Map<String, Object> m = id <= 0 ? null : loadMatch(id);
        String title = "Матч PWP";
        String desc = "Squad в Minecraft: итог боя и составы команд.";
        if (m != null) {
            String winner = String.valueOf(m.get("winner"));
            title = "Бой #" + id + ": " + m.get("map") + " — " + MatchTitles.result(winner);
            desc = "Режим " + MatchTitles.mode(String.valueOf(m.get("mode"))) + " · счёт " + m.get("blueScore") + ":"
                    + m.get("redScore") + " · " + Math.max(1, ((Number) m.get("durationSeconds")).intValue() / 60) + " мин"
                    + (m.get("mvp") != null ? " · лучший — " + m.get("mvp") : "") + ".";
        }
        html(ctx, SitePages.shareHtml(base(ctx), "/m/" + (m != null ? id : ""), m != null ? "/#match/" + id : "/#stats", title, desc));
    }

    private static void shareNews(Context ctx) {
        long id = Params.longOr(ctx.pathParam("id"), -1);
        Map<String, Object> n = null;
        if (id > 0) {
            n = CACHE.get("share:n:" + id, () -> {
                try {
                    for (Map<String, Object> x : NewsRepository.list(50, false))
                        if (((Number) x.get("id")).longValue() == id) return x;
                    return null;
                } catch (Exception e) {
                    LOG.warn("Превью новости {} не собрано", id, e);
                    return null;
                }
            });
        }
        String title = n == null ? "Новости PWP" : String.valueOf(n.get("title"));
        String body = n == null ? "Обновления, события и тех. работы PWP." : SitePages.plain(String.valueOf(n.get("body")));
        if (body.length() > 200) body = body.substring(0, 197) + "…";
        html(ctx, SitePages.shareHtml(base(ctx), "/n/" + (n != null ? id : ""), n != null ? "/#news/" + id : "/#news", title, body));
    }

    /** Подписи режима и итога для превью (сайт показывает те же). */
    static final class MatchTitles {
        private MatchTitles() {}

        static String mode(String m) {
            return switch (m == null ? "" : m.toLowerCase(java.util.Locale.ROOT)) {
                case "aas" -> "Наступление";
                case "raas" -> "Случайное наступление";
                case "invasion" -> "Вторжение";
                case "micro" -> "Плацдарм";
                case "skirmish" -> "Стычка";
                default -> m == null ? "—" : m;
            };
        }

        static String result(String winner) {
            if (winner == null) return "ничья";
            return switch (winner.toUpperCase(java.util.Locale.ROOT)) {
                case "BLUE" -> "победа синих";
                case "RED" -> "победа красных";
                default -> "ничья";
            };
        }
    }
}
