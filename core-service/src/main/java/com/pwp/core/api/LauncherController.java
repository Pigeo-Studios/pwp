package com.pwp.core.api;

import com.pwp.core.CoreApplication;
import com.pwp.core.db.DatabaseManager;
import com.pwp.core.db.PlayerRepository;
import com.pwp.core.db.PunishmentRepository;
import com.pwp.core.model.ApiResponse;
import com.pwp.core.model.Player;
import io.javalin.Javalin;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.*;

public class LauncherController {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(LauncherController.class);

    /**
     * Подпись «что лежит на раздаче»: число и размер файлов манифеста, последняя правка, последний лаунчер.
     * Изменилась — EventWatch шлёт событие {@code update} (лаунчер заранее докачивает изменённое). null — БД нет.
     */
    public static String manifestSignature() {
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement(
                 "SELECT COUNT(*), COALESCE(SUM(file_size), 0), MAX(updated_at), "
                     + "(SELECT MAX(id) FROM launcher_versions) FROM file_manifests");
             ResultSet rs = ps.executeQuery()) {
            if (!rs.next()) return null;
            return rs.getLong(1) + ":" + rs.getLong(2) + ":" + rs.getString(3) + ":" + rs.getString(4);
        } catch (Exception e) {
            log.warn("manifestSignature: БД недоступна — {}", e.toString());
            return null;
        }
    }

    public LauncherController(Javalin app) {

        // ── Check launcher version ──────────────────────────
        app.get("/api/v1/launcher/version", ctx -> {
            String currentVersion = ctx.queryParam("current");
            String plat = ctx.queryParam("platform");
            if (plat == null) plat = "windows";

            var map = new HashMap<String, Object>();
            map.put("latest_version", CoreApplication.projectVersion);
            map.put("update_available", false);
            map.put("download_url", "");
            map.put("sha256", "");
            map.put("mandatory", false);

            String sql = "SELECT version, url, sha256, mandatory FROM launcher_versions ORDER BY id DESC LIMIT 1";
            try (Connection c = DatabaseManager.getConnection();
                 PreparedStatement ps = c.prepareStatement(sql);
                 ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    String latest = rs.getString("version");
                    boolean mandatory = rs.getBoolean("mandatory");
                    map.put("latest_version", latest);
                    if (currentVersion == null || !currentVersion.equals(latest)) {
                        map.put("update_available", true);
                        map.put("download_url", rs.getString("url"));
                        map.put("sha256", rs.getString("sha256"));
                        map.put("mandatory", mandatory);
                    }
                }
            } catch (Exception e) {
                ctx.json(ApiResponse.error("version check failed"));
                return;
            }
            ctx.json(ApiResponse.ok(map));
        });

        // ── Get file manifest ────────────────────────────────
        app.get("/api/v1/launcher/manifest", ctx -> {
            String category = ctx.queryParam("category"); // null = all
            String version = ctx.queryParam("version");

            List<Map<String, Object>> files = new ArrayList<>();
            StringBuilder sql = new StringBuilder(
                "SELECT file_path, file_size, sha256, category, mod_name, mod_description, mod_optional " +
                "FROM file_manifests WHERE 1=1");
            if (category != null && !category.isEmpty()) {
                sql.append(" AND category = ?");
            }
            if (version != null && !version.isEmpty()) {
                sql.append(" AND version = ?");
            }

            try (Connection c = DatabaseManager.getConnection();
                 PreparedStatement ps = c.prepareStatement(sql.toString())) {
                int idx = 1;
                if (category != null && !category.isEmpty()) {
                    ps.setString(idx++, category);
                }
                if (version != null && !version.isEmpty()) {
                    ps.setString(idx, version);
                }
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        Map<String, Object> f = new HashMap<>();
                        f.put("path", rs.getString("file_path"));
                        f.put("size", rs.getLong("file_size"));
                        f.put("sha256", rs.getString("sha256"));
                        f.put("category", rs.getString("category"));
                        f.put("mod_name", rs.getString("mod_name"));
                        f.put("mod_description", rs.getString("mod_description"));
                        f.put("mod_optional", rs.getBoolean("mod_optional"));
                        files.add(f);
                    }
                }
            } catch (Exception e) {
                ctx.json(ApiResponse.error("manifest load failed"));
                return;
            }
            ctx.json(ApiResponse.ok(Map.of("files", files, "total", files.size())));
        });

        // ── Прогресс игрока для карточки «после матча» (лаунчер 5.1): только своё, по сессии ──
        app.get("/api/v1/launcher/progress", ctx -> {
            String uuid = ctx.attribute(com.pwp.core.auth.AuthMiddleware.SESSION_UUID);
            if (uuid == null) {
                ctx.status(401).json(ApiResponse.error("session required"));
                return;
            }
            try {
                com.pwp.core.db.XpRepository.XpData xp = com.pwp.core.db.XpRepository.get(uuid);
                Map<String, Object> q = com.pwp.core.progress.QuestService.current(uuid, System.currentTimeMillis());
                List<Map<String, Object>> last = com.pwp.core.db.PublicStatsRepository.lastMatches(uuid, 1);
                ctx.json(ApiResponse.ok(LauncherProgress.build(
                        xp == null ? com.pwp.api.progress.LevelCurve.FIRST_LEVEL : xp.level,
                        xp == null ? 0 : xp.prestige,
                        xp == null ? 0 : xp.xp,
                        (List<?>) q.get("quests"),
                        last.isEmpty() ? null : last.get(0),
                        com.pwp.core.db.RoleTimeRepository.byPlayer(uuid))));
            } catch (Exception e) {
                log.warn("launcher/progress: {}", e.toString());
                ctx.json(ApiResponse.error("progress unavailable"));
            }
        });

        // ── Submit HWID (sent once on login) ───────────────
        app.post("/api/v1/launcher/submit-hwid", ctx -> {
            SubmitHwidReq req = ctx.bodyAsClass(SubmitHwidReq.class);
            if ((req.sessionToken == null && req.accessToken == null) || req.hwid == null) {
                ctx.json(ApiResponse.error("session_token or access_token and hwid required"));
                return;
            }
            String playerUuid = req.accessToken != null
                ? PlayerRepository.findUuidByAccessToken(req.accessToken)
                : PlayerRepository.findSessionPlayer(req.sessionToken);
            if (playerUuid == null) {
                ctx.json(ApiResponse.error("invalid session"));
                return;
            }
            updateHwidHistory(playerUuid, req.hwid, req.hwidComponents, req.pcName, com.pwp.core.auth.ClientIp.of(ctx), req.flags);
            try (Connection c = DatabaseManager.getConnection();
                 PreparedStatement ps = c.prepareStatement("UPDATE players SET hwid = ? WHERE uuid = ?")) {
                ps.setString(1, req.hwid);
                ps.setString(2, playerUuid);
                ps.executeUpdate();
            } catch (Exception ignored) { log.warn("LauncherController.LauncherController: исключение", ignored); }
            ctx.json(ApiResponse.ok("hwid saved"));
        });

        // ── Get auth token (launcher → Minecraft, backward compat) ──
        app.post("/api/v1/launcher/server-token", ctx -> {
            ServerTokenReq req = ctx.bodyAsClass(ServerTokenReq.class);
            if (req.accessToken == null && req.sessionToken == null) {
                ctx.json(ApiResponse.error("access_token required"));
                return;
            }
            String playerUuid = req.accessToken != null
                ? PlayerRepository.findUuidByAccessToken(req.accessToken)
                : PlayerRepository.findSessionPlayer(req.sessionToken);
            if (playerUuid == null) {
                ctx.json(ApiResponse.error("invalid or expired session"));
                return;
            }
            Player pl = PlayerRepository.findByUuid(playerUuid);
            if (pl == null) {
                ctx.json(ApiResponse.error("account is banned"));
                return;
            }
            if (pl.isBanned) {
                // Лаунчер показывает экран бана: причина и срок (null — навсегда). Текст
                // ошибки прежний — старые лаунчеры ищут его.
                ctx.json(AuthController.banned(pl));
                return;
            }
            // Игровой токен (GameTokens): лаунчер отдаёт его игре вместо токена сессии аккаунта
            String authToken = PlayerRepository.createGameToken(pl.accountId);
            ctx.json(ApiResponse.ok(Map.of(
                "server_token", authToken,
                "accountId", pl.accountId,
                "uuid", playerUuid,
                "username", pl.nickname,
                "role", pl.role,
                "expires_in", 86400,
                // новый лаунчер отдаёт игре этот токен, только если core так сказал (старый core его authlib не знает)
                "game_token", true
            )));
        });

        // ── Шапка лаунчера (волна 2): ник, уровень, надетая нашивка (название), есть ли Telegram — только своё ──
        app.get("/api/v1/launcher/account", ctx -> {
            String uuid = ctx.attribute(com.pwp.core.auth.AuthMiddleware.SESSION_UUID);
            if (uuid == null) {
                ctx.status(401).json(ApiResponse.error("session required"));
                return;
            }
            Player pl = PlayerRepository.findByUuid(uuid);
            if (pl == null) {
                ctx.json(ApiResponse.error("player not found"));
                return;
            }
            com.pwp.core.db.XpRepository.XpData xp = com.pwp.core.db.XpRepository.get(uuid);
            Map<String, Object> m = new HashMap<>();
            m.put("nickname", pl.nickname);
            m.put("level", xp == null ? com.pwp.api.progress.LevelCurve.FIRST_LEVEL : xp.level);
            m.put("telegram", pl.telegramId != null);
            m.put("twofa", pl.launcher2faEnabled);
            Map<String, String> badges = com.pwp.core.db.PublicStatsRepository.badges(uuid);
            m.put("patch", badges.getOrDefault("patch", ""));
            m.put("title", badges.getOrDefault("title", "")); // волна 3Б K: профиль во вкладке «Сообщество»
            Map<String, String> tag = com.pwp.core.db.ClanRepository.tags(java.util.List.of(uuid));
            m.put("clan", tag.getOrDefault(uuid, ""));
            m.put("avatar", PlayerRepository.avatar(uuid)); // волна 3: аватарка в шапке лаунчера
            ctx.json(ApiResponse.ok(m));
        });

        // ── Verify auth token (server-to-server) ──────
        app.post("/api/v1/launcher/verify", ctx -> {
            VerifyReq req = ctx.bodyAsClass(VerifyReq.class);
            if (req.token == null) {
                ctx.json(ApiResponse.error("token required"));
                return;
            }
            Player pl = PlayerRepository.findByAuthToken(req.token);
            if (pl == null) {
                ctx.json(ApiResponse.error("INVALID_TOKEN"));
                return;
            }
            if (pl.isBanned) {
                ctx.json(ApiResponse.error("ACCOUNT_BANNED"));
                return;
            }
            ctx.json(ApiResponse.ok(Map.of(
                "valid", true,
                "accountId", pl.accountId,
                "uuid", pl.uuid,
                "nickname", pl.nickname,
                "role", pl.role
            )));
        });

        // ── File download serving ──────────────────────────
        app.get("/launcher/files/{path}", ctx -> {
            String relPath = ctx.pathParam("path");
            if (relPath.isEmpty() || relPath.contains("..")) {
                ctx.status(400).result("Invalid path"); return;
            }
            java.io.File file = new java.io.File(CoreApplication.config.launcher.filesDir, relPath);
            if (!file.exists() || !file.isFile()) {
                ctx.status(404).result("File not found"); return;
            }
            ctx.contentType(guessMime(relPath));
            ctx.header("Content-Disposition", "attachment; filename=\"" + file.getName() + "\"");
            // потоком, а не readAllBytes: jar по 100+ МБ при -Xmx512M и параллельных загрузках давали OOM
            ctx.header("Content-Length", String.valueOf(file.length()));
            ctx.result(new java.io.FileInputStream(file)); // Javalin закроет поток после отправки
            log.debug("Served: {} ({} bytes)", relPath, file.length());
        });

        // ── Check session by UUID (только UUID, без nickname fallback) ─
        app.post("/api/v1/launcher/check-session", ctx -> {
            CheckSessionReq req = ctx.bodyAsClass(CheckSessionReq.class);
            if (req.uuid == null) {
                ctx.json(ApiResponse.error("uuid required"));
                return;
            }
            boolean valid = false;
            try (Connection c = DatabaseManager.getConnection();
                 PreparedStatement ps = c.prepareStatement(
                     "SELECT 1 FROM sessions WHERE player_uuid = ? AND expires_at > CURRENT_TIMESTAMP LIMIT 1")) {
                ps.setString(1, req.uuid);
                try (ResultSet rs = ps.executeQuery()) {
                    valid = rs.next();
                }
            } catch (Exception e) {
                log.warn("check-session error: {}", e.getMessage());
            }
            ctx.json(Map.of("valid", valid));
        });

        // ── Check ban by UUID ─────────────────────────────
        app.post("/api/v1/launcher/check-ban", ctx -> {
            CheckBanReq req = ctx.bodyAsClass(CheckBanReq.class);
            if (req.uuid == null) {
                ctx.json(ApiResponse.error("uuid required"));
                return;
            }
            try (Connection c = DatabaseManager.getConnection();
                 PreparedStatement ps = c.prepareStatement(
                     "SELECT is_banned, ban_reason, banned_until FROM players WHERE uuid = ?")) {
                ps.setString(1, req.uuid);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        java.sql.Timestamp until = rs.getTimestamp("banned_until");
                        boolean timedOut = until != null && until.before(new java.util.Date());
                        if (timedOut) {
                            try (PreparedStatement up = c.prepareStatement(
                                "UPDATE players SET is_banned = FALSE, ban_reason = NULL, banned_until = NULL WHERE uuid = ?")) {
                                up.setString(1, req.uuid);
                                up.executeUpdate();
                            }
                            ctx.json(Map.of("banned", false));
                        } else if (rs.getBoolean("is_banned")) {
                            ctx.json(Map.of("banned", true, "reason", rs.getString("ban_reason")));
                        } else {
                            ctx.json(Map.of("banned", false));
                        }
                    } else {
                        ctx.json(Map.of("banned", false));
                    }
                }
            } catch (Exception e) {
                ctx.json(ApiResponse.internal("LauncherController", e));
            }
        });

        // ── Batch ban check (игровой сервер опрашивает раз в ~20с) ──
        // Баны + (при anticheat.requireLauncher) состояние сессии лаунчера: {kicks, requireLauncher?, launcher?:
        // [{uuid, state}]}. Новые поля старый мод пропускает; новый мод без них не кикает (LauncherPresence).
        app.post("/api/v1/launcher/ban-check", ctx -> {
            BanCheckReq req = ctx.bodyAsClass(BanCheckReq.class);
            List<Map<String, Object>> kicks = new ArrayList<>();
            List<Map<String, Object>> launcher = new ArrayList<>();
            boolean requireLauncher = CoreApplication.config.anticheat.requireLauncher;
            List<BanCheckPlayer> players = req.players != null ? req.players : Collections.emptyList();
            for (BanCheckPlayer p : players) {
                if (p.uuid == null || p.uuid.isEmpty()) continue;
                if (requireLauncher) {
                    launcher.add(Map.of("uuid", p.uuid, "state", AnticheatController.launcherState(p.uuid).code()));
                }
                String reason = effectiveBanReason(p.uuid, p.ip);
                if (reason == null) {
                    // мультиаккаунт по адресу подключения — только пометка и обращение, без кика (раз в 6 ч на пару)
                    com.pwp.core.auth.MultiAccounts.serverJoin(p.uuid, p.nickname, p.ip);
                    continue;
                }
                Map<String, Object> k = new HashMap<>();
                k.put("uuid", p.uuid);
                k.put("nickname", p.nickname != null ? p.nickname : "");
                k.put("reason", reason);
                kicks.add(k);
                log.info("ban-check KICK {} ({}): {}", p.nickname, p.uuid, reason);
            }
            Map<String, Object> out = new HashMap<>();
            out.put("kicks", kicks);
            // муты чата (волна 3): тем же опросом — общие на все серверы и после перезапуска
            List<String> uuids = new ArrayList<>();
            for (BanCheckPlayer p : players) if (p.uuid != null && !p.uuid.isEmpty()) uuids.add(p.uuid);
            List<Map<String, Object>> mutes = new ArrayList<>();
            try {
                for (Map.Entry<String, Long> m : ChatMuteController.activeFor(uuids).entrySet())
                    mutes.add(Map.of("uuid", m.getKey(), "until", m.getValue()));
            } catch (Exception e) {
                log.warn("ban-check: муты чата не прочитаны: {}", e.getMessage());
            }
            out.put("mutes", mutes);
            if (requireLauncher) {
                out.put("requireLauncher", true);
                out.put("launcher", launcher);
            }
            ctx.json(ApiResponse.ok(out));
        });

        // ── HWID ban check ──────────────────────────────────
        app.post("/api/v1/launcher/check-hwid-ban", ctx -> {
            HwidCheckReq req = ctx.bodyAsClass(HwidCheckReq.class);
            if (req.hwid == null) {
                ctx.json(ApiResponse.error("hwid required"));
                return;
            }
            boolean banned = isHwidBanned(req.hwid);
            ctx.json(ApiResponse.ok(Map.of("banned", banned)));
        });

        // ── Ban player ──────────────────────────────────────
        app.post("/api/v1/launcher/ban", ctx -> {
            BanReq req = ctx.bodyAsClass(BanReq.class);
            if (req.target == null || req.reason == null) {
                ctx.json(ApiResponse.error("target and reason required"));
                return;
            }

            try (Connection c = DatabaseManager.getConnection()) {
                // Parse duration
                String durationStr = req.duration;
                String expiresClause = "NULL";
                String displayDuration = "\u043D\u0430\u0432\u0441\u0435\u0433\u0434\u0430";
                Integer durationMinutes = null;
                int parsed = BanDuration.minutes(durationStr);
                if (parsed == BanDuration.INVALID) {
                    ctx.json(ApiResponse.error("bad duration")); return; // не «навсегда» по опечатке
                }
                if (parsed > 0) {
                    durationMinutes = parsed;
                    expiresClause = "DATE_ADD(NOW(), INTERVAL " + durationMinutes + " MINUTE)";
                    displayDuration = formatDuration(durationMinutes);
                }

                // Lookup target by UUID or nickname
                String uuid = null;
                String nickname = null;
                String hwid = null;
                String lastIp = null;
                Long telegramId = null;
                String targetRole = null;

                String lookupSql = "SELECT uuid, nickname, hwid, last_ip, telegram_id, role FROM players WHERE uuid = ? OR nickname = ?";
                try (PreparedStatement ps = c.prepareStatement(lookupSql)) {
                    ps.setString(1, req.target);
                    ps.setString(2, req.target);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            uuid = rs.getString("uuid");
                            nickname = rs.getString("nickname");
                            hwid = rs.getString("hwid");
                            lastIp = rs.getString("last_ip");
                            telegramId = rs.getLong("telegram_id");
                            targetRole = rs.getString("role");
                        }
                    }
                }

                if (uuid == null) {
                    ctx.json(ApiResponse.error("player not found"));
                    return;
                }

                // бан от имени персонала (панель мода): только младшего по роли — модератор не банит офлайн-админа;
                // без adminUuid (консоль сервера по ключу) — как раньше
                if (req.adminUuid != null && !req.adminUuid.isBlank()) {
                    com.pwp.core.model.Player actor = PlayerRepository.findByUuid(req.adminUuid.trim());
                    // уровень исполнителя, проверенный сервером (op + роль), — только от игрового сервера по ключу API;
                    // сессии и прочие — только роль в БД
                    boolean byServer = "apiKey".equals(ctx.attribute(com.pwp.core.auth.AuthMiddleware.AUTH_KIND));
                    String deny = banRankDenial(
                            actor != null, actor == null ? null : actor.role, byServer ? req.adminLevel : null, targetRole);
                    if (deny != null) {
                        log.warn("Бан {} от {} отклонён: {}", uuid, req.adminUuid, deny);
                        ctx.status(403).json(ApiResponse.error(deny));
                        return;
                    }
                }

                // Ban account
                try (PreparedStatement ps = c.prepareStatement(
                    "UPDATE players SET is_banned = TRUE, ban_reason = ?, banned_until = " + expiresClause + " WHERE uuid = ?")) {
                    ps.setString(1, req.reason);
                    ps.setString(2, uuid);
                    ps.executeUpdate();
                }

                // Ban HWID
                if (hwid != null && !hwid.isEmpty()) {
                    try (PreparedStatement ps = c.prepareStatement(
                        "INSERT IGNORE INTO hwid_bans (hwid, reason, banned_until, created_at) VALUES (?, ?, " + expiresClause + ", NOW())")) {
                        ps.setString(1, hwid);
                        ps.setString(2, req.reason);
                        ps.executeUpdate();
                    }
                }

                // Ban IP (if exists)
                if (lastIp != null && !lastIp.isEmpty()) {
                    try (PreparedStatement ps = c.prepareStatement(
                        "INSERT INTO ip_blocks (ip, blocked_until, reason) VALUES (?, " + expiresClause + ", ?)")) {
                        ps.setString(1, lastIp);
                        ps.setString(2, req.reason);
                        ps.executeUpdate();
                    }
                }

                // Notify via Telegram
                if (telegramId != null && telegramId > 0) {
                    sendBanTelegram(telegramId, nickname, req.reason, displayDuration);
                }

                log.info("Player {} ({}) banned ({}): {}", nickname, uuid, displayDuration, req.reason);

                long caseId = 0;
                try {
                    java.sql.Timestamp expiresTs = null;
                    if (durationMinutes != null) {
                        expiresTs = new java.sql.Timestamp(System.currentTimeMillis() + durationMinutes * 60000L);
                    }
                    caseId = PunishmentRepository.addRecord(uuid, "BAN", req.reason, req.adminUuid, durationMinutes,
                            expiresTs, com.pwp.core.staff.StaffController.category(req.category));
                } catch (Exception e) { log.warn("Бан {}: запись истории не сохранена", uuid, e); }

                ctx.json(ApiResponse.ok(Map.of("uuid", uuid, "nickname", nickname, "duration", displayDuration,
                        "case", caseId)));
            } catch (Exception e) {
                log.error("Ban error", e);
                ctx.status(500).json(ApiResponse.internal("LauncherController", e));
            }
        });

        // ── Unban player ────────────────────────────────────
        app.post("/api/v1/launcher/unban", ctx -> {
            UnbanReq req = ctx.bodyAsClass(UnbanReq.class);
            if (req.target == null) {
                ctx.json(ApiResponse.error("target required"));
                return;
            }

            try (Connection c = DatabaseManager.getConnection()) {
                String lookupSql = "SELECT uuid, nickname, hwid, last_ip, telegram_id FROM players WHERE uuid = ? OR nickname = ?";
                String uuid = null;
                String nickname = null;
                try (PreparedStatement ps = c.prepareStatement(lookupSql)) {
                    ps.setString(1, req.target);
                    ps.setString(2, req.target);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            uuid = rs.getString("uuid");
                            nickname = rs.getString("nickname");
                        }
                    }
                }
                if (uuid == null) {
                    ctx.json(ApiResponse.error("player not found"));
                    return;
                }

                // Get telegramId for notification
                Long tgId = null;
                try (PreparedStatement ps = c.prepareStatement("SELECT telegram_id FROM players WHERE uuid = ?")) {
                    ps.setString(1, uuid);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) tgId = rs.getLong("telegram_id");
                    }
                }

                try (PreparedStatement ps = c.prepareStatement(
                    "UPDATE players SET is_banned = FALSE, ban_reason = NULL, banned_until = NULL WHERE uuid = ?")) {
                    ps.setString(1, uuid);
                    ps.executeUpdate();
                }

                // Полный разбан: снимаем HWID- и IP-баны устройства
                try {
                    PlayerRepository.clearBans(uuid);
                } catch (Exception ignored) { log.warn("LauncherController.LauncherController: исключение", ignored); }

                try {
                    PunishmentRepository.addRecord(uuid, "UNBAN", null, req.adminUuid, null, null);
                } catch (Exception ignored) { log.warn("LauncherController.LauncherController: исключение", ignored); }

                if (tgId != null && tgId > 0) {
                    sendUnbanTelegram(tgId, nickname);
                }

                log.info("Player {} ({}) unbanned", nickname, uuid);
                ctx.json(ApiResponse.ok(Map.of("uuid", uuid, "nickname", nickname)));
            } catch (Exception e) {
                log.error("Unban error", e);
                ctx.status(500).json(ApiResponse.internal("LauncherController", e));
            }
        });

        // ── Warn player ──────────────────────────────────────
        app.post("/api/v1/launcher/warn", ctx -> {
            WarnReq req = ctx.bodyAsClass(WarnReq.class);
            if (req.target == null || req.reason == null) {
                ctx.json(ApiResponse.error("target and reason required"));
                return;
            }

            try (Connection c = DatabaseManager.getConnection()) {
                String uuid = null;
                String nickname = null;
                String lookupSql = "SELECT uuid, nickname FROM players WHERE uuid = ? OR nickname = ?";
                try (PreparedStatement ps = c.prepareStatement(lookupSql)) {
                    ps.setString(1, req.target);
                    ps.setString(2, req.target);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            uuid = rs.getString("uuid");
                            nickname = rs.getString("nickname");
                        }
                    }
                }

                if (uuid == null) {
                    ctx.json(ApiResponse.error("player not found"));
                    return;
                }

                PunishmentRepository.addRecord(uuid, "WARN", req.reason, req.adminUuid, null, null);
                log.info("Player {} ({}) warned by {}: {}", nickname, uuid, req.adminUuid, req.reason);
                ctx.json(ApiResponse.ok(Map.of("uuid", uuid, "nickname", nickname)));
            } catch (Exception e) {
                log.error("Warn error", e);
                ctx.status(500).json(ApiResponse.internal("LauncherController", e));
            }
        });
    }

    private static void sendBanTelegram(Long telegramId, String nickname, String reason, String duration) {
        if (telegramId == null) return;
        com.pwp.core.bots.BotOutbox.send(telegramId, "ban",
                "⛔ <b>Аккаунт заблокирован</b>\n\n"
                + "Причина: " + com.pwp.core.bots.BotOutbox.escapeHtml(reason) + "\n"
                + "Срок: " + com.pwp.core.bots.BotOutbox.escapeHtml(duration) + "\n\n"
                + "Не согласны — напишите администрации в Discord или в чат PWP.");
    }

    private static void sendUnbanTelegram(Long telegramId, String nickname) {
        if (telegramId == null) return;
        com.pwp.core.bots.BotOutbox.send(telegramId, "unban", "✅ <b>Блокировка снята</b>\n\nМожно снова играть. Приятной игры!");
    }

    /** Минуты срока; мусор — исключение (правило — {@link BanDuration}). */
    public static int parseDuration(String s) {
        int m = BanDuration.minutes(s);
        if (m <= 0) throw new IllegalArgumentException("bad duration: " + s);
        return m;
    }

    private static String formatDuration(int minutes) {
        if (minutes < 60) return minutes + " \u043C\u0438\u043D";
        if (minutes < 1440) return (minutes / 60) + " \u0447";
        return (minutes / 1440) + " \u0434\u043D\u0435\u0439";
    }

    private static boolean isHwidBanned(String hwid) {
        String sql = "SELECT banned_until FROM hwid_bans WHERE hwid = ? LIMIT 1";
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, hwid);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return false;
                java.sql.Timestamp until = rs.getTimestamp("banned_until");
                if (until != null && until.before(new java.util.Date())) {
                    try (PreparedStatement del = c.prepareStatement(
                        "DELETE FROM hwid_bans WHERE hwid = ?")) {
                        del.setString(1, hwid);
                        del.executeUpdate();
                    }
                    return false;
                }
                return true;
            }
        } catch (Exception e) {
            return false;
        }
    }

    /** Проверка IP-бана: null blocked_until = вечный. Истёкшие — снимает. */
    private static boolean isIpBlocked(String ip) {
        String sql = "SELECT blocked_until FROM ip_blocks WHERE ip = ? ORDER BY id DESC LIMIT 1";
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, ip);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return false;
                java.sql.Timestamp until = rs.getTimestamp("blocked_until");
                if (until != null && until.before(new java.util.Date())) {
                    try (PreparedStatement del = c.prepareStatement(
                        "DELETE FROM ip_blocks WHERE ip = ?")) {
                        del.setString(1, ip);
                        del.executeUpdate();
                    }
                    return false;
                }
                return true;
            }
        } catch (Exception e) {
            return false;
        }
    }

    /** Причина бана игрока (аккаунт/HWID/IP) или null, если не забанен. Истёкшие баны снимает. */
    private static String effectiveBanReason(String uuid, String ip) {
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement(
                 "SELECT is_banned, ban_reason, banned_until, hwid FROM players WHERE uuid = ?")) {
            ps.setString(1, uuid);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return null;
                java.sql.Timestamp until = rs.getTimestamp("banned_until");
                boolean isBanned = rs.getBoolean("is_banned");
                if (isBanned) {
                    if (until != null && until.before(new java.util.Date())) {
                        PlayerRepository.setBan(uuid, false, null);
                    } else {
                        String reason = rs.getString("ban_reason");
                        return reason != null && !reason.isEmpty() ? reason : "Вы забанены";
                    }
                }
                String hwid = rs.getString("hwid");
                if (hwid != null && !hwid.isEmpty() && isHwidBanned(hwid)) {
                    return "Ваше устройство забанено";
                }
                if (ip != null && !ip.isEmpty() && isIpBlocked(ip)) {
                    return "Ваш IP-адрес забанен";
                }
            }
        } catch (Exception e) {
            log.warn("ban-check failed for {}: {}", uuid, e.getMessage());
        }
        return null;
    }

    private static void updateHwidHistory(String uuid, String hwid, String components, String pcName, String ip, int flags) {
        String sql = "INSERT INTO hwid_history (account_uuid, hwid, hwid_components, pc_name, ip, flags) " +
                     "VALUES (?, ?, ?, ?, ?, ?)";
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, uuid);
            ps.setString(2, hwid);
            if (components != null && components.length() > 2000) components = components.substring(0, 2000);
            ps.setString(3, components);
            if (pcName != null && pcName.length() > 128) pcName = pcName.substring(0, 128);
            ps.setString(4, pcName);
            ps.setString(5, ip);
            ps.setInt(6, flags);
            ps.executeUpdate();
        } catch (Exception ignored) { log.warn("LauncherController.updateHwidHistory: исключение", ignored); }
    }

    private static String guessMime(String path) {
        if (path.endsWith(".jar")) return "application/java-archive";
        if (path.endsWith(".json")) return "application/json";
        if (path.endsWith(".zip")) return "application/zip";
        if (path.endsWith(".png")) return "image/png";
        if (path.endsWith(".jpg") || path.endsWith(".jpeg")) return "image/jpeg";
        if (path.endsWith(".txt")) return "text/plain";
        if (path.endsWith(".cfg") || path.endsWith(".conf") || path.endsWith(".toml"))
            return "text/plain";
        return "application/octet-stream";
    }

    private static class ServerTokenReq {
        public String sessionToken;
        public String accessToken;
        public String hwid;
    }

    private static class SubmitHwidReq {
        public String sessionToken;
        public String accessToken;
        public String hwid;
        public String hwidComponents;
        public String pcName;
        public int flags;
    }

    private static class HwidCheckReq {
        public String hwid;
    }

    /**
     * Проверка ранга для бана от имени персонала: null — можно; иначе причина. Лестница — {@code AccessLevel.outranks}
     * (как {@code StaffAccess.requireOutranks}): только строго младшего, владелец — потолок. {@code serverLevel} —
     * уровень исполнителя, который мод посчитал сам ({@code AccessLevel.combine(op, роль)}): передавать только для
     * запроса игрового сервера по ключу API (доверенный), иначе null; берётся max с ролью в БД — op без роли в БД
     * не получает отказ.
     */
    static String banRankDenial(boolean actorFound, String actorRole, String serverLevel, String targetRole) {
        boolean claimed = serverLevel != null && !serverLevel.isBlank();
        if (!actorFound && !claimed) return "admin not found";
        com.pwp.api.security.AccessLevel actor = com.pwp.api.security.AccessLevel.fromRole(actorRole);
        if (claimed) {
            actor = com.pwp.api.security.AccessLevel.max(actor, com.pwp.api.security.AccessLevel.parse(serverLevel));
        }
        if (!actor.isStaff()) return "not staff";
        if (!actor.outranks(com.pwp.api.security.AccessLevel.fromRole(targetRole))) {
            return "target rank is not lower than yours";
        }
        return null;
    }

    public static class BanReq {
        public String target;
        public String reason;
        public String duration; // "30m", "2h", "7d", "perm"
        public String adminUuid;
        /** Уровень исполнителя по серверу ({@code AccessLevel.name()}); учитывается только по ключу API. */
        public String adminLevel;
        /** Категория шаблона наказаний (PunishTemplates), необязательно. */
        public String category;
    }

    public static class UnbanReq {
        public String target;
        public String adminUuid;
    }

    public static class WarnReq {
        public String target;
        public String reason;
        public String adminUuid;
    }

    public static class CheckBanReq {
        public String uuid;
    }

    public static class BanCheckReq {
        public List<BanCheckPlayer> players;
    }

    public static class BanCheckPlayer {
        public String uuid;
        public String nickname;
        public String ip;
    }

    public static class CheckSessionReq {
        public String uuid;
        public String nickname;
    }

    public static class VerifyReq {
        public String token;
    }
}
