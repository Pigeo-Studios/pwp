package com.pwp.core.api;

import com.pwp.core.db.CommunityRepository;
import com.pwp.core.db.PlayerRepository;
import com.pwp.core.model.ApiResponse;
import com.pwp.core.model.Player;
import com.pwp.core.model.PlayerProfile;
import com.pwp.core.model.PlayerStats;
import io.javalin.Javalin;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Публичное API для сайта (этап 10d) — без авторизации ({@code /api/v1/public/} в {@code AuthMiddleware}),
 * только чтение и только то, что можно показывать всем: ник, статистика, ранг. Нет uuid-паролей-почты-IP,
 * нет IP/портов серверов. Лимит запросов — общий IP rate-limit core.
 *
 * <ul>
 *   <li>{@code GET /api/v1/public/online} — общий онлайн и серверы (карта, режим, фракции, тикеты)
 *   <li>{@code GET /api/v1/public/top?by=kd|kills|wins|playtime&limit=} — таблица лидеров
 *   <li>{@code GET /api/v1/public/player/{nickname}} — профиль игрока
 *   <li>{@code GET /api/v1/public/bans} — активные баны (ник, с, до; без причины)
 *   <li>{@code GET /api/v1/public/stats?days=7|30} — итоги сервера, онлайн и пик, график матчей/игроков по дням,
 *       популярные режимы и роли (этап 11, кэш 60 с)
 *   <li>{@code GET /api/v1/public/site} — ссылки сайта (лаунчер, Discord, Telegram, бот) и текст расписания
 *   <li>{@code GET /api/v1/public/health} — состояние серверов за час: TPS, MSPT, heap, CPU, стабильность, обрывы;
 *       нагрузка машины и связь core с БД (без IP и портов)
 *   <li>{@code GET /api/v1/public/seeding} — «до боя не хватает N»: онлайн сети, пороги лобби, идущий матч (этап 9)
 * </ul>
 */
public class PublicController {
    private static final Set<String> ORDER = Set.of("kd", "kills", "wins", "playtime");
    /** Агрегаты сайта и страницы игроков — не чаще раза в минуту на ключ (этап 11). */
    static final PublicStats.Cached CACHE = new PublicStats.Cached(PublicStats.TTL_MS, System::currentTimeMillis);
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(PublicController.class);

    public PublicController(Javalin app) {
        app.get("/api/v1/public/online", ctx -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("online", NetworkController.publicTotalOnline());
            m.put("servers", NetworkController.publicServers());
            ctx.json(ApiResponse.ok(m));
        });

        app.get("/api/v1/public/health", ctx -> ctx.json(ApiResponse.ok(health(System.currentTimeMillis()))));

        app.get("/api/v1/public/seeding", ctx -> ctx.json(ApiResponse.ok(NetworkController.publicSeeding())));

        app.get("/api/v1/public/stats", ctx -> {
            int days = "7".equals(ctx.queryParam("days")) ? 7 : 30;
            Map<String, Object> m = CACHE.get("stats:" + days, () -> loadStats(days));
            if (m == null) {
                ctx.status(503).json(ApiResponse.error("stats unavailable"));
                return;
            }
            // онлайн — живой, не из кэша
            Map<String, Object> out = new LinkedHashMap<>(m);
            out.put("online", NetworkController.publicTotalOnline());
            out.put("peak", Math.max(NetworkController.recordOnline(), NetworkController.publicTotalOnline()));
            ctx.json(ApiResponse.ok(out));
        });

        app.get("/api/v1/public/top", ctx -> {
            String by = ctx.queryParam("by");
            if (by == null || !ORDER.contains(by)) by = "kd";
            int limit = Params.intParam(ctx, "limit", 25, 1, 100);
            List<Map<String, Object>> out = new ArrayList<>();
            int place = 1;
            for (PlayerProfile pp : PlayerRepository.getLeaderboard(by, limit, 0)) {
                Map<String, Object> e = stats(pp.player.nickname, pp.stats);
                e.put("place", place++);
                e.put("level", pp.level);
                e.put("prestige", pp.prestige);
                out.add(e);
            }
            ctx.json(ApiResponse.ok(out));
        });

        app.get("/api/v1/public/player/{nickname}", ctx -> {
            Player p = CommunityController.byNickname(ctx.pathParam("nickname"));
            if (p == null) {
                ctx.status(404).json(ApiResponse.error("player not found"));
                return;
            }
            PlayerStats s = PlayerRepository.getStats(p.uuid);
            Map<String, Object> m = stats(p.nickname, s == null ? new PlayerStats() : s);
            m.put("firstJoin", p.firstJoin);
            m.put("lastJoin", p.lastJoin);
            int rank = PlayerRepository.getPlayerRank(p.uuid, "kd");
            m.put("rankKd", rank > 0 ? rank : 0); // 0 — не в топе (непроверенный аккаунт или без статистики)
            m.put("verified", p.telegramId != null); // значок «проверен» (AccountTrust); номер Telegram не уходит
            m.put("avatar", PlayerRepository.avatar(p.uuid)); // волна 3: нашивка или пусто (картинка — /patch/<id>.png)
            // значок «Поддерживает PWP» со ступенью (docs/SUPPORT.md) — как значок в игре, виден всем; срок и стаж не уходят
            m.put("supporter", com.pwp.core.support.SupportService.state(p.uuid).tier(System.currentTimeMillis()));
            // кто смотрит (вошёл на сайт — по cookie, бот и без входа — чужой): приватность профиля и «в сети»
            String viewer = com.pwp.core.auth.WebAuth.optionalUuid(ctx);
            com.pwp.api.social.Privacy.Settings ps = com.pwp.core.db.PrivacyRepository.get(p.uuid);
            // всё открыто — связь не нужна (частый случай не трогает БД): чужому видно то же, что своему
            com.pwp.api.social.Privacy.Relation rel = ps.get(com.pwp.api.social.Privacy.Field.PROFILE) == com.pwp.api.social.Privacy.Audience.ALL
                            && ps.get(com.pwp.api.social.Privacy.Field.ONLINE) == com.pwp.api.social.Privacy.Audience.ALL
                    ? com.pwp.api.social.Privacy.Relation.STRANGER
                    : com.pwp.core.db.PrivacyRepository.relation(viewer, p.uuid);
            // чужим — только «в сети / не в сети» (WhereNow, волна 3Б), и то если игрок не закрыл (Privacy.ONLINE)
            m.put("online", com.pwp.api.social.WhereNow.online(
                    com.pwp.core.social.Presence.shown(p.uuid, rel, System.currentTimeMillis())));
            m.put("banned", p.isBanned && !PlayerRepository.isBanExpired(p));
            m.put("suppliesDelivered", s == null ? 0 : s.suppliesDelivered);
            // командная игра за всё время — свои дела игрока, не текущий бой: врагу ничего не раскрывает
            m.put("teamPlay", teamPlay(s == null ? new PlayerStats() : s));
            // этап 11: уровень, любимая роль, последние матчи, титул и нашивка (кэш 60 с на игрока)
            Map<String, Object> extra = CACHE.get("player:" + p.uuid, () -> loadPlayerExtra(p.uuid));
            if (extra != null) m.putAll(extra);
            // тег клана (ссылка на #clans/<ТЕГ>)
            try {
                String tag = com.pwp.core.db.ClanRepository.tags(java.util.List.of(p.uuid)).get(p.uuid);
                if (tag != null) m.put("clan", tag);
            } catch (java.sql.SQLException e) {
                org.slf4j.LoggerFactory.getLogger(PublicController.class).warn("Клан игрока не прочитан: {}", e.getMessage());
            }
            hideDetails(m, ps, rel);
            ctx.json(ApiResponse.ok(m));
        });

        app.get("/api/v1/public/bans", ctx -> ctx.json(ApiResponse.ok(CommunityRepository.activeBans(500))));

        // задания недели — одни на всех (pwp-logic WeeklyQuests): сайт показывает «чем заняться» без входа
        app.get("/api/v1/public/quests", ctx -> ctx.json(ApiResponse.ok(weekQuests(System.currentTimeMillis()))));

        // ссылки и расписание для главной сайта — из config.json → site (siteInfo)
        app.get("/api/v1/public/site", ctx -> ctx.json(ApiResponse.ok(siteInfo(com.pwp.core.CoreApplication.config.site))));
    }

    /**
     * Приватность профиля ({@code Privacy.PROFILE}): не разрешено смотрящему — без статистики, последних матчей, роли
     * и дат ({@code Privacy.PROFILE_DETAILS}), с пометкой {@code hidden} и тем, кому открыт ({@code hiddenFor}: CIRCLE /
     * NOBODY). Ник, уровень, клан, значки и место в топе остаются: от топов не скрываются.
     */
    static void hideDetails(Map<String, Object> m, com.pwp.api.social.Privacy.Settings s, com.pwp.api.social.Privacy.Relation rel) {
        // закрыл «в сети» — время последнего входа тоже не видно: по нему так же следят, когда игрок заходит
        if (!com.pwp.api.social.Privacy.allows(s, com.pwp.api.social.Privacy.Field.ONLINE, rel)) m.remove("lastJoin");
        if (com.pwp.api.social.Privacy.allows(s, com.pwp.api.social.Privacy.Field.PROFILE, rel)) return;
        for (String k : com.pwp.api.social.Privacy.PROFILE_DETAILS) m.remove(k);
        m.put("hidden", true);
        m.put("hiddenFor", s.get(com.pwp.api.social.Privacy.Field.PROFILE).name());
    }

    /**
     * Публичная часть {@code config.json → site}: ссылки (лаунчер, Discord, Telegram-канал, бот регистрации) и текст
     * расписания. Ссылка не {@code http(s)://} уходит пустой строкой — сайт кладёт её в {@code href}, а пустая прячет
     * кнопку. Ничего, кроме этих полей, наружу не идёт.
     */
    static Map<String, Object> siteInfo(com.pwp.core.CoreApplication.SiteConfig s) {
        if (s == null) s = new com.pwp.core.CoreApplication.SiteConfig();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("launcherUrl", safeUrl(s.launcherUrl));
        m.put("discordUrl", safeUrl(s.discordUrl));
        m.put("telegramUrl", safeUrl(s.telegramUrl));
        m.put("botUrl", safeUrl(s.botUrl));
        m.put("supportUrl", safeUrl(s.supportUrl));
        String schedule = s.schedule == null ? "" : s.schedule.trim();
        m.put("schedule", schedule.length() > 200 ? schedule.substring(0, 200) : schedule);
        return m;
    }

    static String safeUrl(String url) {
        if (url == null) return "";
        String u = url.trim();
        String low = u.toLowerCase(java.util.Locale.ROOT);
        boolean web = low.startsWith("https://") || low.startsWith("http://");
        return web && u.length() <= 300 && u.chars().noneMatch(c -> c <= ' ' || c == '"' || c == '<' || c == '>') ? u : "";
    }

    private static Map<String, Object> loadStats(int days) {
        try {
            java.time.LocalDate today = java.time.LocalDate.now(PublicStats.MSK);
            java.time.LocalDate from = today.minusDays(days);
            long sinceMs = from.atStartOfDay(PublicStats.MSK).toInstant().toEpochMilli();
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("totals", com.pwp.core.db.PublicStatsRepository.totals());
            m.putAll(PublicStats.aggregate(
                    com.pwp.core.db.PublicStatsRepository.recentMatches(sinceMs, from.toString()),
                    com.pwp.core.db.PublicStatsRepository.recentPlayers(sinceMs, from.toString()),
                    today,
                    days));
            return m;
        } catch (Exception e) {
            LOG.warn("Публичная статистика: не удалось посчитать", e);
            return null;
        }
    }

    private static Map<String, Object> loadPlayerExtra(String uuid) {
        try {
            Map<String, Object> m = new LinkedHashMap<>();
            com.pwp.core.db.XpRepository.XpData xp = com.pwp.core.db.XpRepository.get(uuid);
            int level = xp == null ? com.pwp.api.progress.LevelCurve.FIRST_LEVEL : xp.level;
            long inLevel = xp == null ? 0 : xp.xp;
            long cost = com.pwp.api.progress.LevelCurve.cost(level);
            m.put("level", level);
            m.put("prestige", xp == null ? 0 : xp.prestige);
            m.put("xp", inLevel);
            m.put("xpNext", cost);
            m.put("levelProgress", PublicStats.levelProgress(inLevel, cost));
            m.put("favoriteRole", PublicStats.favorite(com.pwp.core.db.PublicStatsRepository.roleCounts(uuid)));
            m.put("lastMatches", com.pwp.core.db.PublicStatsRepository.lastMatches(uuid, 10));
            m.putAll(com.pwp.core.db.PublicStatsRepository.badges(uuid));
            // прогресс заданий — личное (волна 2): только владельцу — /api/v1/me/quests (сайт), /api/v1/quests/{uuid}
            // (бот и игра по ключу); публично — лишь знак «Основатель»
            Map<String, Object> q = com.pwp.core.progress.QuestService.current(uuid, System.currentTimeMillis());
            m.put("founder", q.get("founder"));
            return m;
        } catch (Exception e) {
            LOG.warn("Публичный профиль: не удалось дополнить", e);
            return null;
        }
    }

    /** Задания недели без данных игроков: id, вид, цель, награда и конец недели (мс, МСК). */
    static Map<String, Object> weekQuests(long now) {
        java.time.LocalDate week = com.pwp.api.progress.WeeklyQuests.weekStart(now);
        List<Map<String, Object>> quests = new ArrayList<>();
        for (com.pwp.api.progress.WeeklyQuests.Quest q : com.pwp.api.progress.WeeklyQuests.forWeek(week)) {
            Map<String, Object> o = new LinkedHashMap<>();
            o.put("id", q.id());
            o.put("kind", q.kind().id());
            o.put("target", q.target());
            o.put("rewardXp", q.rewardXp());
            o.put("rewardCoins", q.rewardCoins());
            quests.add(o);
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("weekStart", week.toString());
        m.put("endsAt", com.pwp.api.progress.WeeklyQuests.weekEndsAt(week));
        m.put("quests", quests);
        return m;
    }

    private static Map<String, Object> stats(String nickname, PlayerStats s) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("nickname", nickname);
        m.put("kills", s.kills);
        m.put("deaths", s.deaths);
        m.put("assists", s.assists);
        m.put("kd", s.getKd());
        m.put("wins", s.wins);
        m.put("losses", s.losses);
        m.put("matches", s.matchesPlayed);
        m.put("revives", s.revives);
        m.put("captures", s.captures);
        m.put("vehiclesDestroyed", s.vehiclesDestroyed);
        m.put("playtimeHours", s.playtimeSeconds / 3600);
        return m;
    }

    /** Командная игра за всё время для публичного профиля (сайт, лаунчер): только счётчики, без uuid. */
    static Map<String, Object> teamPlay(PlayerStats s) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("fobsBuilt", s.fobsBuilt);
        m.put("ralliesPlaced", s.ralliesPlaced);
        m.put("spawnsOn", s.spawnsOn);
        m.put("fobKills", s.fobKills);
        m.put("rallyKills", s.rallyKills);
        m.put("defends", s.defends);
        m.put("transports", s.transports);
        m.put("vehicleAssists", s.vehicleAssists);
        return m;
    }

    private static volatile long dbCheckedAt;
    private static volatile boolean dbOk;

    /** Состояние для сайта: серверы ({@code ServerHealth}), машина ({@code HostLoad}), БД — проверка не чаще 15 с. */
    static Map<String, Object> health(long now) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("now", now);
        m.put("okTps", com.pwp.core.metrics.ServerHealth.OK_TPS);
        m.put("badTps", com.pwp.core.metrics.ServerHealth.BAD_TPS);
        List<Map<String, Object>> servers = com.pwp.core.metrics.ServerHealth.INSTANCE.snapshot(now);
        for (Map<String, Object> s : servers) {
            String role = NetworkController.publicRole(String.valueOf(s.get("name")));
            if (role != null) s.put("role", role);
        }
        m.put("servers", servers);
        m.put("host", com.pwp.core.metrics.HostLoad.snapshot(now));
        m.put("db", dbAlive(now));
        return m;
    }

    private static boolean dbAlive(long now) {
        if (now - dbCheckedAt < 15_000L) return dbOk;
        dbCheckedAt = now;
        try (var c = com.pwp.core.db.DatabaseManager.getDataSource().getConnection()) {
            dbOk = c.isValid(2);
        } catch (java.sql.SQLException | RuntimeException e) {
            LOG.warn("Проверка БД для /public/health не прошла", e);
            dbOk = false;
        }
        return dbOk;
    }
}
