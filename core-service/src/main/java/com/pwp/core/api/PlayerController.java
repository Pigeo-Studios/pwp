package com.pwp.core.api;

import com.pwp.core.CoreApplication;
import com.pwp.core.db.PlayerRepository;
import com.pwp.core.db.CurrencyRepository;
import com.pwp.core.db.XpRepository;
import com.pwp.core.db.CosmeticsRepository;
import com.pwp.core.model.*;
import io.javalin.Javalin;
import io.javalin.http.NotFoundResponse;

import java.sql.SQLException;
import java.util.List;

public class PlayerController {

    public PlayerController(Javalin app, CoreApplication.Config config) {
        app.post("/api/v1/player/load", ctx -> {
            LoadRequest load = ctx.bodyAsClass(LoadRequest.class);
            String uuid = load == null ? null : load.uuid;
            // коды по смыслу (400 ввод, 404 нет игрока); сайт, боты и лаунчер этот путь не зовут, мод читает 4xx как
            // success:false с тем же текстом
            if (uuid == null) {
                ctx.status(400).json(ApiResponse.error("uuid is required"));
                return;
            }
            Player player = PlayerRepository.findByUuid(uuid);
            if (player == null) {
                ctx.status(404).json(ApiResponse.error("player not found"));
                return;
            }
            PlayerStats stats = PlayerRepository.getStats(uuid);
            XpRepository.XpData xp = XpRepository.get(uuid);
            long coins = CurrencyRepository.getBalance(uuid);
            List<CosmeticItem> cosmetics = CosmeticsRepository.getInventory(uuid);

            PlayerProfile profile = new PlayerProfile();
            profile.player = player;
            profile.stats = stats;
            profile.coins = coins;
            profile.xp = xp != null ? xp.xp : 0;
            profile.level = xp != null ? xp.level : 1;
            profile.prestige = xp != null ? xp.prestige : 0;
            profile.cosmetics = cosmetics;
            profile.verified = player.telegramId != null; // значок «проверен» (AccountTrust)
            PlayerRepository.fillBadge(profile, uuid); // этап 8: титул и нашивка у ника
            try {
                profile.roleTime = com.pwp.core.db.RoleTimeRepository.byPlayer(uuid); // ранги ролей (фича 9 AAS)
            } catch (java.sql.SQLException e) {
                profile.roleTime = java.util.Map.of();
            }
            ctx.json(ApiResponse.ok(isOtherSession(ctx, uuid) ? publicView(profile, sessionUuid(ctx)) : profile));
        });

        app.post("/api/v1/player/create", ctx -> {
            CreateRequest req = ctx.bodyAsClass(CreateRequest.class);
            if (req == null || req.uuid == null || req.nickname == null) {
                ctx.status(400).json(ApiResponse.error("uuid and nickname are required"));
                return;
            }
            PlayerRepository.createOrUpdate(req.uuid, req.nickname);
            ctx.json(ApiResponse.ok("player created"));
        });

        app.post("/api/v1/player/save", ctx -> {
            SaveRequest req = ctx.bodyAsClass(SaveRequest.class);
            if (req == null || req.uuid == null || req.stats == null) {
                ctx.status(400).json(ApiResponse.error("uuid and stats are required"));
                return;
            }
            PlayerRepository.updateStats(req.uuid, req.stats);
            ctx.json(ApiResponse.ok("stats saved"));
        });

        app.get("/api/v1/player/{uuid}", ctx -> {
            String uuid = ctx.pathParam("uuid");
            Player player = PlayerRepository.findByUuid(uuid);
            if (player == null) throw new NotFoundResponse();

            PlayerStats stats = PlayerRepository.getStats(uuid);
            XpRepository.XpData xp = XpRepository.get(uuid);
            long coins = CurrencyRepository.getBalance(uuid);
            List<CosmeticItem> cosmetics = CosmeticsRepository.getInventory(uuid);

            PlayerProfile profile = new PlayerProfile();
            profile.player = player;
            profile.stats = stats;
            profile.coins = coins;
            profile.xp = xp != null ? xp.xp : 0;
            profile.level = xp != null ? xp.level : 1;
            profile.prestige = xp != null ? xp.prestige : 0;
            profile.cosmetics = cosmetics;
            profile.verified = player.telegramId != null; // значок «проверен» (AccountTrust)
            PlayerRepository.fillBadge(profile, uuid); // этап 8: титул и нашивка у ника
            try {
                profile.roleTime = com.pwp.core.db.RoleTimeRepository.byPlayer(uuid); // ранги ролей (фича 9 AAS)
            } catch (java.sql.SQLException e) {
                profile.roleTime = java.util.Map.of();
            }
            ctx.json(ApiResponse.ok(isOtherSession(ctx, uuid) ? publicView(profile, sessionUuid(ctx)) : profile));
        });

        // Профиль игрока в игре (волна 3): только публичный вид (publicView — как сайту и чужой сессии) и клан.
        // Читает игровой сервер по ключу (сессии лаунчера этот путь не открыт: SESSION_READ его не знает).
        app.get("/api/v1/player/{uuid}/public", ctx -> {
            String uuid = ctx.pathParam("uuid");
            Player player = PlayerRepository.findByUuid(uuid);
            if (player == null) throw new NotFoundResponse();
            PlayerProfile profile = new PlayerProfile();
            profile.player = player;
            profile.stats = PlayerRepository.getStats(uuid);
            XpRepository.XpData xp = XpRepository.get(uuid);
            profile.xp = xp != null ? xp.xp : 0;
            profile.level = xp != null ? xp.level : 1;
            profile.prestige = xp != null ? xp.prestige : 0;
            profile.cosmetics = CosmeticsRepository.getInventory(uuid);
            profile.verified = player.telegramId != null;
            PlayerRepository.fillBadge(profile, uuid);
            try {
                profile.roleTime = com.pwp.core.db.RoleTimeRepository.byPlayer(uuid);
            } catch (SQLException e) {
                profile.roleTime = java.util.Map.of();
            }
            java.util.Map<String, Object> out = new java.util.LinkedHashMap<>();
            // кто смотрит — игровой сервер шлёт ?viewer=<uuid> (путь только по ключу): приватность профиля
            String viewer = ctx.queryParam("viewer");
            out.put("profile", publicView(profile, viewer == null ? "" : viewer));
            java.util.Map<String, Object> tag = com.pwp.core.db.ClanRepository.tagInfo(List.of(player.uuid))
                    .get(player.uuid);
            if (tag != null) {
                java.util.Map<String, Object> clan = new java.util.LinkedHashMap<>();
                clan.put("tag", tag.get("t"));
                clan.put("color", tag.get("c"));
                clan.put("style", tag.get("s"));
                com.pwp.core.db.ClanRepository.Clan c = com.pwp.core.db.ClanRepository.byTag(String.valueOf(tag.get("t")));
                clan.put("name", c == null ? "" : c.name());
                out.put("clan", clan);
            }
            ctx.json(ApiResponse.ok(out));
        });

        // Роль игрока (user/support/admin/owner) — для уровня доступа в игре (PwpPermissions), без профиля;
        // supportUntil — «Поддержка PWP»: сроки ступеней [до1, до2, до3] (мс, 0 — нет): значок у ника, место в очереди,
        // эффекты лобби; действующую ступень мод считает сам по своим часам (docs/SUPPORT.md); supportFree — «Всем всё»
        // (ступень эффектов лобби для каждого, 0 — выключено)
        app.get("/api/v1/player/{uuid}/role", ctx -> {
            String uuid = ctx.pathParam("uuid");
            Player player = PlayerRepository.findByUuid(uuid);
            if (player == null) throw new NotFoundResponse();
            ctx.json(ApiResponse.ok(java.util.Map.of(
                    "uuid", player.uuid,
                    "role", player.role == null ? "user" : player.role,
                    "supportUntil", com.pwp.core.support.SupportService.untils(player.uuid),
                    "supportFree", com.pwp.core.support.SupportService.freeTier())));
        });

        app.get("/api/v1/leaderboard", ctx -> {
            String orderBy = ctx.queryParam("orderBy") != null ? ctx.queryParam("orderBy") : "kills";
            int page = Params.intParam(ctx, "page", 1, 1, 10_000);
            int limit = Params.intParam(ctx, "limit", 50, 1, 100);
            int offset = (page - 1) * limit;

            List<PlayerProfile> list = PlayerRepository.getLeaderboard(orderBy, limit, offset);
            long total = PlayerRepository.getRankedCount();
            ctx.json(ApiResponse.ok(new LeaderboardResponse(list, total, page, limit)));
        });

        app.get("/api/v1/player/{uuid}/rank", ctx -> {
            String uuid = ctx.pathParam("uuid");
            String orderBy = ctx.queryParam("orderBy") != null ? ctx.queryParam("orderBy") : "kills";
            Player player = PlayerRepository.findByUuid(uuid);
            if (player == null) throw new NotFoundResponse();

            PlayerStats stats = PlayerRepository.getStats(uuid);
            int rank = PlayerRepository.getPlayerRank(uuid, orderBy);
            long total = PlayerRepository.getRankedCount();

            ctx.json(ApiResponse.ok(new RankResponse(uuid, player.nickname, rank, total, stats)));
        });

        // заглушка отвечала success:true «not implemented» — вызывающий думал, что бан выдан. Бан — /api/v1/launcher/ban
        app.post("/api/v1/player/ban", ctx -> ctx.status(410).json(ApiResponse.error("use /api/v1/launcher/ban")));
    }

    private static class LoadRequest { public String uuid; }
    private static class CreateRequest { public String uuid; public String nickname; }
    private static class SaveRequest { public String uuid; public PlayerStats stats; }
    private static class LeaderboardResponse {
        public List<PlayerProfile> players; public long total; public int page; public int limit;
        LeaderboardResponse(List<PlayerProfile> p, long t, int pg, int lim) {
            players = p; total = t; page = pg; limit = lim;
        }
    }
    private static class RankResponse {
        public String uuid; public String nickname; public int rank; public long total; public PlayerStats stats;
        RankResponse(String u, String n, int r, long t, PlayerStats s) {
            uuid = u; nickname = n; rank = r; total = t; stats = s;
        }
    }

    /** Сессия лаунчера смотрит чужой профиль (сервер по ключу и сам игрок получают полный). */
    static boolean isOtherSession(io.javalin.http.Context ctx, String uuid) {
        if (!"session".equals(ctx.attribute(com.pwp.core.auth.AuthMiddleware.AUTH_KIND))) return false;
        String own = ctx.attribute(com.pwp.core.auth.AuthMiddleware.SESSION_UUID);
        return own == null || !own.equalsIgnoreCase(uuid);
    }

    /**
     * Чужой профиль — то, что и так видно в игре и на сайте: ник, статистика, уровень, надетое, титул, ранги ролей.
     * Без Coins, номера аккаунта, логина, доната, причины и срока бана и без всего инвентаря (только надетое).
     */
    /** Владелец сессии лаунчера (пусто — не сессия). */
    static String sessionUuid(io.javalin.http.Context ctx) {
        String own = ctx.attribute(com.pwp.core.auth.AuthMiddleware.SESSION_UUID);
        return own == null ? "" : own;
    }

    /** Публичный вид для смотрящего {@code viewer}: приватность профиля закрыта — без подробностей ({@link #hide}). */
    static PlayerProfile publicView(PlayerProfile full, String viewer) {
        PlayerProfile v = publicView(full);
        String owner = full.player == null ? "" : full.player.uuid;
        if (!com.pwp.core.db.PrivacyRepository.allows(viewer, owner, com.pwp.api.social.Privacy.Field.PROFILE)) hide(v);
        // закрыл «в сети» — и время последнего входа не видно (по нему видно, когда игрок заходит), как на сайте
        else if (v.player != null
                && !com.pwp.core.db.PrivacyRepository.allows(viewer, owner, com.pwp.api.social.Privacy.Field.ONLINE)) {
            v.player.lastJoin = null;
        }
        return v;
    }

    /** Убрать подробности ({@code Privacy.PROFILE}): статистику, ранги ролей, даты входа. */
    static void hide(PlayerProfile v) {
        v.stats = null;
        v.roleTime = null;
        if (v.player != null) {
            v.player.firstJoin = null;
            v.player.lastJoin = null;
        }
        v.hidden = Boolean.TRUE;
    }

    static PlayerProfile publicView(PlayerProfile full) {
        PlayerProfile v = new PlayerProfile();
        if (full.player != null) {
            Player p = new Player();
            p.uuid = full.player.uuid;
            p.nickname = full.player.nickname;
            p.role = full.player.role;
            p.firstJoin = full.player.firstJoin;
            p.lastJoin = full.player.lastJoin;
            p.isBanned = full.player.isBanned;
            v.player = p;
        }
        v.stats = full.stats;
        v.xp = full.xp;
        v.level = full.level;
        v.prestige = full.prestige;
        v.cosmetics = full.cosmetics == null
                ? null
                : full.cosmetics.stream().filter(c -> c.equipped).toList();
        v.verified = full.verified;
        v.title = full.title;
        v.titleName = full.titleName;
        v.patch = full.patch;
        v.roleTime = full.roleTime;
        return v;
    }
}
