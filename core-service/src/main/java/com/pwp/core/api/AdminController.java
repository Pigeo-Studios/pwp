package com.pwp.core.api;

import com.pwp.core.CoreApplication;
import com.pwp.core.anticheat.AnticheatPolicy;
import com.pwp.core.db.DatabaseManager;
import com.pwp.core.db.PlayerRepository;
import com.pwp.core.db.PunishmentRepository;
import com.pwp.core.model.ApiResponse;
import com.pwp.core.model.Player;
import io.javalin.Javalin;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.*;

public class AdminController {

    private static final Logger log = LoggerFactory.getLogger(AdminController.class);

    public AdminController(Javalin app) {

        // All admin endpoints verify the caller has admin/owner role

        app.post("/api/v1/admin/find-user", ctx -> {
            FindUserReq req = ctx.bodyAsClass(FindUserReq.class);
            if (req.query == null) {
                ctx.json(ApiResponse.error("query required")); return;
            }
            Player pl = PlayerRepository.findAny(req.query);
            if (pl == null) {
                ctx.json(ApiResponse.error("user not found")); return;
            }
            // Истёкший временный бан снимаем и показываем фактический статус
            if (pl.isBanned && PlayerRepository.isBanExpired(pl)) {
                try {
                    PlayerRepository.setBan(pl.uuid, false, null);
                    pl.isBanned = false;
                    pl.banReason = null;
                    pl.bannedUntil = null;
                } catch (Exception ignored) { log.warn("AdminController.AdminController: исключение", ignored); }
            }
            Map<String, Object> m = new HashMap<>();
            m.put("uuid", pl.uuid); m.put("login", pl.login); m.put("nickname", pl.nickname);
            // почта, Telegram и IP — только с правом player.private (помощнику и модератору — нет)
            boolean priv = com.pwp.core.staff.PersonalFields.allowed(ctx);
            com.pwp.core.staff.PersonalFields.put(m, "email", maskEmail(pl.email), priv);
            com.pwp.core.staff.PersonalFields.put(m, "telegram_id", pl.telegramId, priv);
            com.pwp.core.staff.PersonalFields.put(m, "last_ip", pl.lastIp, priv);
            m.put("role", pl.role); m.put("is_banned", pl.isBanned); m.put("ban_reason", pl.banReason);
            m.put("registered_at", pl.firstJoin); m.put("last_login", pl.lastJoin);
            m.put("2fa_enabled", pl.launcher2faEnabled); m.put("privacy_accepted", pl.privacyPolicyAccepted);
            ctx.json(ApiResponse.ok(m));
        });

        app.post("/api/v1/admin/ban", ctx -> {
            verifyAdmin(ctx);
            BanReq req = ctx.bodyAsClass(BanReq.class);
            Player pl = PlayerRepository.findByUuid(req.uuid);
            if (pl == null) {
                ctx.json(ApiResponse.error("user not found")); return;
            }
            // duration — формат как в /pwpban: "30m", "2h", "7d", "perm" (по умолчанию вечно)
            String expiresClause = "NULL";
            Integer durationMinutes = null;
            int parsed = BanDuration.minutes(req.duration);
            if (parsed == BanDuration.INVALID) {
                ctx.json(ApiResponse.error("bad duration")); return; // не «навсегда» по опечатке
            }
            if (parsed > 0) {
                durationMinutes = parsed;
                expiresClause = "DATE_ADD(NOW(), INTERVAL " + durationMinutes + " MINUTE)";
            }
            // бан дольше недели и навсегда — punish.ban.perm; наказать равного/старшего нельзя
            com.pwp.core.staff.StaffAccess.require(ctx,
                    com.pwp.api.security.StaffPerm.forBan(durationMinutes == null ? 0 : durationMinutes));
            com.pwp.core.staff.StaffAccess.requireOutranks(ctx, pl.role);
            java.sql.Timestamp expiresTs = durationMinutes != null
                    ? new java.sql.Timestamp(System.currentTimeMillis() + durationMinutes * 60000L) : null;
            PlayerRepository.setBan(req.uuid, true, req.reason, expiresTs);
            banDevice(req.uuid, req.reason, expiresClause);
            PlayerRepository.log(req.uuid, "ban", com.pwp.core.auth.ClientIp.of(ctx), "reason: " + req.reason);
            try {
                PunishmentRepository.addRecord(req.uuid, "BAN", req.reason,
                        ctx.attribute("adminUuid"), durationMinutes, expiresTs,
                        com.pwp.core.staff.StaffController.category(req.category));
            } catch (Exception ignored) { log.warn("AdminController.AdminController: исключение", ignored); }
            ctx.json(ApiResponse.ok("user banned"));
        });

        app.post("/api/v1/admin/unban", ctx -> {
            verifyAdmin(ctx);
            ReqUuid req = ctx.bodyAsClass(ReqUuid.class);
            if (PlayerRepository.findByUuid(req.uuid) == null) {
                ctx.json(ApiResponse.error("user not found")); return;
            }
            PlayerRepository.setBan(req.uuid, false, null);
            PlayerRepository.log(req.uuid, "unban", com.pwp.core.auth.ClientIp.of(ctx), null);
            try {
                PlayerRepository.clearBans(req.uuid);
            } catch (Exception ignored) { log.warn("AdminController.AdminController: исключение", ignored); }
            try {
                PunishmentRepository.addRecord(req.uuid, "UNBAN", null,
                        ctx.attribute("adminUuid"), null, null);
            } catch (Exception ignored) { log.warn("AdminController.AdminController: исключение", ignored); }
            ctx.json(ApiResponse.ok("user unbanned"));
        });

        app.post("/api/v1/admin/set-role", ctx -> {
            // Allow setting role with API key (used by bot for bootstrap)
            SetRoleReq req = ctx.bodyAsClass(SetRoleReq.class);
            // сперва право (хоть какое-то на роли), потом поиск: иначе без права по ответу видно, есть ли uuid
            if (!com.pwp.core.staff.StaffAccess.has(ctx, com.pwp.api.security.StaffPerm.STAFF_ROLES_JUNIOR)
                    && !com.pwp.core.staff.StaffAccess.has(ctx, com.pwp.api.security.StaffPerm.STAFF_ROLES)) {
                com.pwp.core.staff.StaffAccess.require(ctx, com.pwp.api.security.StaffPerm.STAFF_ROLES_JUNIOR);
            }
            if (PlayerRepository.findByUuid(req.uuid) == null) {
                ctx.json(ApiResponse.error("user not found")); return;
            }
            List<String> valid = List.of("user", "helper", "moderator", "support", "admin", "owner");
            if (req.role == null || !valid.contains(req.role)) {
                ctx.json(ApiResponse.error("invalid role: " + String.join(", ", valid))); return;
            }
            // помощника и модератора назначает staff.roles.junior (админ), админа и владельца — staff.roles
            // (владелец); снять старшего — то же право, что назначить. Ключ API (бот, первичная настройка) — всё.
            Player target = PlayerRepository.findByUuid(req.uuid);
            com.pwp.api.security.AccessLevel newLevel = com.pwp.api.security.AccessLevel.fromRole(req.role);
            com.pwp.api.security.AccessLevel oldLevel = com.pwp.api.security.AccessLevel.fromRole(
                    target == null ? null : target.role);
            boolean senior = newLevel.atLeast(com.pwp.api.security.AccessLevel.ADMIN)
                    || oldLevel.atLeast(com.pwp.api.security.AccessLevel.ADMIN);
            com.pwp.core.staff.StaffAccess.require(ctx, senior
                    ? com.pwp.api.security.StaffPerm.STAFF_ROLES
                    : com.pwp.api.security.StaffPerm.STAFF_ROLES_JUNIOR);
            // роль персонала — только проверенному аккаунту (Telegram 1 к 1, AccountTrust); снять роль можно всегда
            if (newLevel.atLeast(com.pwp.api.security.AccessLevel.HELPER) && target != null && target.telegramId == null) {
                ctx.json(ApiResponse.error(com.pwp.api.security.AccountTrust.NOT_VERIFIED)); return;
            }
            PlayerRepository.setRole(req.uuid, req.role);
            PlayerRepository.log(req.uuid, "role_change", com.pwp.core.auth.ClientIp.of(ctx), "new role: " + req.role + " by " + adminName(ctx));
            ctx.json(ApiResponse.ok("role changed to " + req.role));
        });

        app.get("/api/v1/admin/pending-resets", ctx -> {
            verifyAdmin(ctx);
            ctx.json(ApiResponse.ok(PlayerRepository.findPendingResets()));
        });

        app.post("/api/v1/admin/resolve-reset", ctx -> {
            verifyAdmin(ctx);
            ResolveResetReq req = ctx.bodyAsClass(ResolveResetReq.class);
            // кто решил — из проверенной сессии; по ключу — uuid из тела, только если это и правда админ
            PlayerRepository.resolveReset(req.resetId, actorUuid(ctx, req.adminUuid), req.status);
            ctx.json(ApiResponse.ok(Map.of("status", req.status)));
        });

        app.get("/api/v1/admin/logs", ctx -> {
            verifyAdmin(ctx);
            int limit = parseInt(ctx.queryParam("limit"), 20);
            int offset = parseInt(ctx.queryParam("offset"), 0);
            List<PlayerRepository.LogEntry> logs = PlayerRepository.getLogs(Math.min(limit, 100), offset);
            // staff.audit — модератор; IP в журнале — только с player.private (null Gson не пишет — ключа нет)
            if (!com.pwp.core.staff.PersonalFields.allowed(ctx)) for (PlayerRepository.LogEntry e : logs) e.ip = null;
            ctx.json(ApiResponse.ok(logs));
        });

        app.post("/api/v1/admin/broadcast", ctx -> {
            verifyAdmin(ctx);
            BroadcastReq req = ctx.bodyAsClass(BroadcastReq.class);
            if (req.message == null || req.message.isBlank()) {
                ctx.json(ApiResponse.error("message required")); return;
            }
            List<Long> tgIds = PlayerRepository.getTelegramIdsForBroadcast();
            PlayerRepository.log(actorUuid(ctx, req.adminUuid), "broadcast", com.pwp.core.auth.ClientIp.of(ctx), "sent to " + tgIds.size() + " users");
            // рассылает бот: ему нужен список адресатов (раньше уходило только число — бот слал пустому списку)
            ctx.json(ApiResponse.ok(Map.of("recipient_count", tgIds.size(), "telegram_ids", tgIds)));
        });

        app.post("/api/v1/admin/delete-account", ctx -> {
            verifyAdmin(ctx);
            DeleteAccountReq req = ctx.bodyAsClass(DeleteAccountReq.class);
            Player pl = null;
            if (req.uuid != null) pl = PlayerRepository.findByUuid(req.uuid);
            else if (req.telegramId > 0) {
                // на Telegram владельца бывает несколько аккаунтов (TelegramShare) — тогда только по uuid
                var all = PlayerRepository.findAllByTelegramId(req.telegramId);
                if (all.size() > 1) {
                    ctx.json(ApiResponse.error("several accounts on this telegram, pass uuid")); return;
                }
                pl = all.isEmpty() ? null : all.get(0);
            }
            if (pl == null) {
                ctx.json(ApiResponse.error("player not found")); return;
            }
            try (var c = com.pwp.core.db.DatabaseManager.getConnection();
                 var ps = c.prepareStatement("UPDATE players SET login = NULL, email = NULL, password_hash = NULL, telegram_id = NULL WHERE uuid = ?")) {
                ps.setString(1, pl.uuid); ps.executeUpdate();
                // входы удалённого аккаунта гаснут сразу: лаунчер, сайт, игровые токены (проверка безопасности 13.12)
                com.pwp.core.auth.Accounts.closeAllSessions(pl);
            } catch (Exception e) {
                ctx.json(ApiResponse.error("delete failed")); return;
            }
            ctx.json(ApiResponse.ok("account data cleared"));
        });

        app.get("/api/v1/admin/stats", ctx -> {
            verifyAdmin(ctx);
            Map<String, Object> out = new HashMap<>();
            String[] queries = {
                "SELECT COUNT(*) c FROM players",
                "SELECT COUNT(*) c FROM players WHERE is_banned = TRUE",
                "SELECT COUNT(*) c FROM player_logs WHERE action = 'login' AND created_at > DATE_SUB(CURRENT_TIMESTAMP, INTERVAL 24 HOUR)",
                "SELECT COUNT(*) c FROM player_logs WHERE action = 'login_failed' AND created_at > DATE_SUB(CURRENT_TIMESTAMP, INTERVAL 24 HOUR)",
            };
            String[] keys = { "totalUsers", "bannedUsers", "authSuccess24h", "authFailure24h" };
            try (var c = com.pwp.core.db.DatabaseManager.getConnection()) {
                for (int i = 0; i < queries.length; i++) {
                    try (var ps = c.prepareStatement(queries[i]); var rs = ps.executeQuery()) {
                        out.put(keys[i], rs.next() ? rs.getLong(1) : 0L);
                    }
                }
            } catch (Exception e) {
                ctx.json(ApiResponse.error("stats failed"));
                return;
            }
            ctx.json(ApiResponse.ok(out));
        });

        // ── Текущий админ (для оболочки дашборда) ────────────────
        app.get("/api/v1/admin/me", ctx -> {
            verifyAdmin(ctx);
            String adminUuid = ctx.attribute("adminUuid");
            Player pl = adminUuid == null ? null : PlayerRepository.findByUuid(adminUuid);
            if (adminUuid == null) {
                // вход по ключу API: всё, что можно владельцу
                List<String> all = new java.util.ArrayList<>();
                for (com.pwp.api.security.StaffPerm p : com.pwp.api.security.StaffPerm.values()) all.add(p.id);
                ctx.json(ApiResponse.ok(Map.of("login", "api-key", "level", "OWNER", "role", "owner", "perms", all)));
                return;
            }
            if (pl == null) {
                ctx.json(ApiResponse.error("not found"));
                return;
            }
            com.pwp.api.security.AccessLevel level = com.pwp.api.security.AccessLevel.fromRole(pl.role);
            List<String> perms = new java.util.ArrayList<>();
            for (com.pwp.api.security.StaffPerm p : com.pwp.api.security.StaffPermTable.current().granted(level)) {
                perms.add(p.id);
            }
            ctx.json(ApiResponse.ok(Map.of(
                "uuid", pl.uuid,
                "login", pl.login == null ? pl.nickname : pl.login,
                "nickname", pl.nickname,
                "role", pl.role,
                "level", level.name(),
                "perms", perms
            )));
        });

        // ── Выход из веб-модерации: гасит саму сессию (строку sessions), а не только токен в браузере ──
        app.post("/api/v1/admin/logout", ctx -> {
            verifyAdmin(ctx);
            if (ctx.attribute("adminUuid") != null) {
                // verifyAdmin уже проверил заголовок «Bearer <токен>»
                PlayerRepository.deleteSession(ctx.header("Authorization").substring("Bearer ".length()));
            }
            ctx.json(ApiResponse.ok(Map.of()));
        });

        // ── Список банов (актуальное состояние: последняя запись по игроку) ──
        app.get("/api/v1/admin/anticheat/bans", ctx -> {
            verifyAdmin(ctx);
            boolean priv = com.pwp.core.staff.PersonalFields.allowed(ctx);
            List<Map<String, Object>> items = new ArrayList<>();
            String sql = "SELECT p.uuid, p.nickname, ph.type, ph.reason, ph.created_at, ph.expires_at "
                + "FROM punishment_history ph "
                + "JOIN (SELECT player_uuid, MAX(id) AS max_id FROM punishment_history "
                + "      WHERE type IN ('BAN', 'UNBAN') GROUP BY player_uuid) m ON ph.id = m.max_id "
                + "JOIN players p ON p.uuid = ph.player_uuid "
                // актуальное состояние: последняя запись — BAN и он не истёк (UNBAN не показываем)
                + "WHERE ph.type = 'BAN' AND (ph.expires_at IS NULL OR ph.expires_at > CURRENT_TIMESTAMP) "
                + "ORDER BY ph.id DESC LIMIT 200";
            try (var c = com.pwp.core.db.DatabaseManager.getConnection();
                 var ps = c.prepareStatement(sql);
                 var rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> m = new HashMap<>();
                    m.put("kind", "account");
                    m.put("uuid", rs.getString("uuid"));
                    m.put("nickname", rs.getString("nickname"));
                    m.put("type", rs.getString("type"));
                    m.put("reason", rs.getString("reason"));
                    m.put("created_at", String.valueOf(rs.getTimestamp("created_at")));
                    m.put("expires_at", rs.getTimestamp("expires_at") == null ? null : String.valueOf(rs.getTimestamp("expires_at")));
                    items.add(m);
                }
            } catch (Exception e) {
                ctx.json(ApiResponse.error("bans load failed"));
                return;
            }
            String hwidSql = "SELECT hwid, reason, created_at, banned_until FROM hwid_bans ORDER BY id DESC LIMIT 200";
            try (var c = com.pwp.core.db.DatabaseManager.getConnection();
                 var ps = c.prepareStatement(hwidSql);
                 var rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> m = new HashMap<>();
                    m.put("kind", "hwid");
                    m.put("uuid", null);
                    // строка HWID-бана: сам HWID — только с player.private (anticheat.view — модератор);
                    // без права ника нет, сайт покажет «—»
                    m.put("nickname", priv ? rs.getString("hwid") : null);
                    m.put("type", "BAN");
                    m.put("reason", rs.getString("reason"));
                    m.put("created_at", String.valueOf(rs.getTimestamp("created_at")));
                    m.put("expires_at", rs.getTimestamp("banned_until") == null ? null : String.valueOf(rs.getTimestamp("banned_until")));
                    items.add(m);
                }
            } catch (Exception e) {
                ctx.json(ApiResponse.error("hwid bans load failed"));
                return;
            }
            ctx.json(ApiResponse.ok(items));
        });

        // ── Anticheat admin ────────────────────────────────────────

        app.get("/api/v1/admin/anticheat/detections", ctx -> {
            verifyAdmin(ctx);
            int limit = Math.min(parseInt(ctx.queryParam("limit"), 50), 200);
            int offset = Math.max(parseInt(ctx.queryParam("offset"), 0), 0);
            Integer minSev = ctx.queryParam("minSeverity") == null ? null : parseInt(ctx.queryParam("minSeverity"), 0);
            Integer since = ctx.queryParam("sinceHours") == null ? null : parseInt(ctx.queryParam("sinceHours"), 0);
            AnticheatPolicy.Filter f = AnticheatPolicy.detectionFilter(ctx.queryParam("type"), ctx.queryParam("player"),
                minSev, ctx.queryParam("source"), ctx.queryParam("verdict"), since,
                !"1".equals(ctx.queryParam("withAlive")));
            List<Map<String, Object>> items = new ArrayList<>();
            long total = 0;
            String from = " FROM anticheat_detections d LEFT JOIN players p ON p.uuid = d.player_uuid" + f.where();
            String sql = "SELECT d.id, d.player_uuid, p.nickname, d.launch_token, d.source, d.type, "
                + "d.signature, d.details, d.severity, d.created_at, d.verdict, d.verdict_by"
                + from + " ORDER BY d.id DESC LIMIT ? OFFSET ?";
            try (var c = com.pwp.core.db.DatabaseManager.getConnection();
                 var cnt = c.prepareStatement("SELECT COUNT(*)" + from);
                 var ps = c.prepareStatement(sql)) {
                int i = 1;
                for (Object v : f.params()) { cnt.setObject(i, v); ps.setObject(i, v); i++; }
                try (var rs = cnt.executeQuery()) { if (rs.next()) total = rs.getLong(1); }
                ps.setInt(i++, limit);
                ps.setInt(i, offset);
                try (var rs = ps.executeQuery()) {
                    while (rs.next()) {
                        Map<String, Object> m = new HashMap<>();
                        m.put("id", rs.getLong("id"));
                        m.put("player_uuid", rs.getString("player_uuid"));
                        m.put("nickname", rs.getString("nickname"));
                        m.put("launch_token", com.pwp.core.staff.PersonalFields.tokenPrefix(rs.getString("launch_token")));
                        m.put("source", rs.getString("source"));
                        m.put("type", rs.getString("type"));
                        m.put("signature", rs.getString("signature"));
                        m.put("details", rs.getString("details"));
                        m.put("severity", rs.getInt("severity"));
                        m.put("created_at", String.valueOf(rs.getTimestamp("created_at")));
                        m.put("verdict", rs.getString("verdict"));
                        m.put("verdict_by", rs.getString("verdict_by"));
                        items.add(m);
                    }
                }
            } catch (Exception e) {
                log.warn("detections load failed", e);
                ctx.json(ApiResponse.error("detections load failed"));
                return;
            }
            ctx.json(ApiResponse.ok(Map.of("items", items, "total", total)));
        });

        // ── Вердикт модератора по детекту: ложное срабатывание / подтверждён / снять ──
        app.post("/api/v1/admin/anticheat/detections/{id}/verdict", ctx -> {
            verifyAdmin(ctx);
            long id = parseInt(ctx.pathParam("id"), 0);
            VerdictReq req = ctx.bodyAsClass(VerdictReq.class);
            String verdict = req == null || req.verdict == null || req.verdict.isBlank() ? null : req.verdict;
            if (id <= 0 || (verdict != null && !AnticheatPolicy.VERDICTS.contains(verdict))) {
                ctx.status(400).json(ApiResponse.error("bad verdict"));
                return;
            }
            String by = adminName(ctx, req == null ? null : req.by);
            try (var c = com.pwp.core.db.DatabaseManager.getConnection();
                 var ps = c.prepareStatement("UPDATE anticheat_detections SET verdict = ?, verdict_by = ? WHERE id = ?")) {
                ps.setString(1, verdict);
                ps.setString(2, verdict == null ? null : by);
                ps.setLong(3, id);
                if (ps.executeUpdate() == 0) { ctx.status(404).json(ApiResponse.error("not found")); return; }
            } catch (Exception e) {
                log.warn("verdict failed", e);
                ctx.json(ApiResponse.error("verdict failed"));
                return;
            }
            log.info("AC verdict: detection={} verdict={} by={}", id, verdict, by);
            ctx.json(ApiResponse.ok(Map.of("id", id, "verdict", verdict == null ? "" : verdict)));
        });

        // ── Запрос кадра экрана у игрока (модератор). Запрос = запись аудита; агент снимет
        //    кадр на ближайшем heartbeat (если игра запущена в течение 10 минут). ──
        app.post("/api/v1/admin/anticheat/screenshot-request", ctx -> {
            verifyAdmin(ctx);
            ShotRequestReq req = ctx.bodyAsClass(ShotRequestReq.class);
            if (req == null || req.uuid == null || req.uuid.isBlank()) {
                ctx.status(400).json(ApiResponse.error("uuid required"));
                return;
            }
            String reason = req.reason == null ? "" : req.reason.trim();
            if (reason.isEmpty()) {
                ctx.status(400).json(ApiResponse.error("reason required"));
                return;
            }
            Player target = PlayerRepository.findByUuid(req.uuid.trim());
            if (target == null) { ctx.status(404).json(ApiResponse.error("player not found")); return; }
            String id = AnticheatController.createShotRequest(target.uuid, adminName(ctx, req.by), "модератор: " + reason);
            if (id == null) { ctx.json(ApiResponse.error("request failed")); return; }
            ctx.json(ApiResponse.ok(Map.of("id", id, "online", hasLiveSession(target.uuid))));
        });

        app.get("/api/v1/admin/anticheat/signatures", ctx -> {
            verifyAdmin(ctx);
            List<Map<String, Object>> items = new ArrayList<>();
            String sql = "SELECT id, kind, pattern, match_type, hash, severity, enabled, created_at "
                + "FROM anticheat_blacklist ORDER BY id DESC LIMIT 500";
            try (var c = com.pwp.core.db.DatabaseManager.getConnection();
                 var ps = c.prepareStatement(sql);
                 var rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> m = new HashMap<>();
                    m.put("id", rs.getLong("id"));
                    m.put("kind", rs.getString("kind"));
                    m.put("pattern", rs.getString("pattern"));
                    m.put("matchType", rs.getString("match_type"));
                    m.put("hash", rs.getString("hash"));
                    m.put("severity", rs.getInt("severity"));
                    m.put("enabled", rs.getBoolean("enabled"));
                    m.put("created_at", String.valueOf(rs.getTimestamp("created_at")));
                    items.add(m);
                }
            } catch (Exception e) {
                ctx.json(ApiResponse.error("signatures load failed"));
                return;
            }
            ctx.json(ApiResponse.ok(items));
        });

        app.post("/api/v1/admin/anticheat/signatures", ctx -> {
            verifyAdmin(ctx);
            SigReq req = ctx.bodyAsClass(SigReq.class);
            String matchType = req.matchType == null || req.matchType.isEmpty() ? "substring" : req.matchType;
            if (!List.of("substring", "exact", "word", "regex", "hash", "string-literal").contains(matchType)) {
                ctx.json(ApiResponse.error("invalid matchType"));
                return;
            }
            // Для hash-правил паттерн пустой, обязателен хеш; для остальных — паттерн
            String pattern = req.pattern == null ? "" : req.pattern;
            String hash = req.hash == null ? "" : req.hash.trim();
            if ("hash".equals(matchType)) {
                if (hash.isEmpty() || !hash.matches("[0-9a-fA-F]{64}")) {
                    ctx.json(ApiResponse.error("hash required (64 hex)"));
                    return;
                }
                pattern = "";
            } else if (pattern.isEmpty()) {
                ctx.json(ApiResponse.error("pattern required"));
                return;
            }
            String kind = req.kind == null ? "" : req.kind;
            try (var c = com.pwp.core.db.DatabaseManager.getConnection();
                 var ps = c.prepareStatement(
                     "INSERT INTO anticheat_blacklist (kind, pattern, match_type, hash, severity) VALUES (?, ?, ?, ?, ?) "
                     + "ON DUPLICATE KEY UPDATE kind = VALUES(kind), match_type = VALUES(match_type), hash = VALUES(hash), severity = VALUES(severity), enabled = TRUE")) {
                ps.setString(1, kind);
                ps.setString(2, pattern);
                ps.setString(3, matchType);
                ps.setString(4, hash);
                ps.setInt(5, req.severity);
                ps.executeUpdate();
            } catch (Exception e) {
                ctx.json(ApiResponse.error("signature add failed"));
                return;
            }
            ctx.json(ApiResponse.ok("signature saved"));
        });

        app.post("/api/v1/admin/anticheat/signatures/{id}/toggle", ctx -> {
            verifyAdmin(ctx);
            int id = parseInt(ctx.pathParam("id"), 0);
            if (id <= 0) { ctx.json(ApiResponse.error("bad id")); return; }
            try (var c = com.pwp.core.db.DatabaseManager.getConnection();
                 var ps = c.prepareStatement(
                     "UPDATE anticheat_blacklist SET enabled = NOT enabled WHERE id = ?")) {
                ps.setInt(1, id);
                ps.executeUpdate();
            } catch (Exception e) {
                ctx.json(ApiResponse.error("toggle failed"));
                return;
            }
            ctx.json(ApiResponse.ok("toggled"));
        });

        app.post("/api/v1/admin/anticheat/signatures/{id}/delete", ctx -> {
            verifyAdmin(ctx);
            int id = parseInt(ctx.pathParam("id"), 0);
            if (id <= 0) { ctx.json(ApiResponse.error("bad id")); return; }
            try (var c = com.pwp.core.db.DatabaseManager.getConnection();
                 var ps = c.prepareStatement("DELETE FROM anticheat_blacklist WHERE id = ?")) {
                ps.setInt(1, id);
                ps.executeUpdate();
            } catch (Exception e) {
                ctx.json(ApiResponse.error("delete failed"));
                return;
            }
            ctx.json(ApiResponse.ok("deleted"));
        });

        // ── Скриншоты ─────────────────────────────────────────────
        app.get("/api/v1/admin/anticheat/screenshots", ctx -> {
            verifyAdmin(ctx);
            int limit = Math.min(parseInt(ctx.queryParam("limit"), 50), 200);
            List<Map<String, Object>> items = new ArrayList<>();
            String uuid = ctx.queryParam("uuid");
            boolean byPlayer = uuid != null && !uuid.isBlank();
            String sql = "SELECT s.id, s.player_uuid, p.nickname, s.width, s.height, s.created_at, "
                + "s.requested_by, s.reason, rp.nickname AS requested_by_name "
                + "FROM anticheat_screenshots s LEFT JOIN players p ON p.uuid = s.player_uuid "
                + "LEFT JOIN players rp ON rp.uuid = s.requested_by "
                + (byPlayer ? "WHERE s.player_uuid = ? " : "")
                + "ORDER BY s.id DESC LIMIT ?";
            try (var c = com.pwp.core.db.DatabaseManager.getConnection();
                 var ps = c.prepareStatement(sql)) {
                int i = 1;
                if (byPlayer) ps.setString(i++, uuid.trim());
                ps.setInt(i, limit);
                try (var rs = ps.executeQuery()) {
                    while (rs.next()) {
                        Map<String, Object> m = new HashMap<>();
                        m.put("id", rs.getLong("id"));
                        m.put("player_uuid", rs.getString("player_uuid"));
                        m.put("nickname", rs.getString("nickname"));
                        m.put("width", rs.getInt("width"));
                        m.put("height", rs.getInt("height"));
                        m.put("created_at", String.valueOf(rs.getTimestamp("created_at")));
                        String rb = rs.getString("requested_by");
                        String rbName = rs.getString("requested_by_name");
                        m.put("requested_by", rbName != null ? rbName : rb);
                        m.put("reason", rs.getString("reason"));
                        items.add(m);
                    }
                }
            } catch (Exception e) {
                ctx.json(ApiResponse.error("screenshots load failed"));
                return;
            }
            ctx.json(ApiResponse.ok(items));
        });

        app.get("/api/v1/admin/anticheat/screenshots/{id}/image", ctx -> {
            verifyAdmin(ctx);
            long id = parseInt(ctx.pathParam("id"), 0);
            if (id <= 0) { ctx.json(ApiResponse.error("bad id")); return; }
            String path = null;
            try (var c = com.pwp.core.db.DatabaseManager.getConnection();
                 var ps = c.prepareStatement("SELECT file_path FROM anticheat_screenshots WHERE id = ?")) {
                ps.setLong(1, id);
                try (var rs = ps.executeQuery()) {
                    if (rs.next()) path = rs.getString("file_path");
                }
            } catch (Exception e) {
                ctx.json(ApiResponse.error("load failed"));
                return;
            }
            File f = path == null ? null : new File(path);
            if (f == null || !f.exists()) {
                ctx.status(404).json(ApiResponse.error("not found"));
                return;
            }
            ctx.contentType("image/jpeg");
            ctx.header("Cache-Control", "private, max-age=3600");
            ctx.result(java.nio.file.Files.readAllBytes(f.toPath()));
        });

        app.get("/api/v1/admin/anticheat/sessions", ctx -> {
            verifyAdmin(ctx);
            boolean priv = com.pwp.core.staff.PersonalFields.allowed(ctx);
            List<Map<String, Object>> items = new ArrayList<>();
            String sql = "SELECT s.launch_token, s.hwid, s.last_heartbeat, s.created_at, s.expires_at, p.nickname "
                + "FROM anticheat_sessions s LEFT JOIN players p ON p.uuid = s.player_uuid "
                + "ORDER BY s.id DESC LIMIT 200";
            try (var c = com.pwp.core.db.DatabaseManager.getConnection();
                 var ps = c.prepareStatement(sql);
                 var rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> m = new HashMap<>();
                    m.put("launch_token", com.pwp.core.staff.PersonalFields.tokenPrefix(rs.getString("launch_token")));
                    // anticheat.view — модератор; сам HWID — только с player.private
                    com.pwp.core.staff.PersonalFields.put(m, "hwid", rs.getString("hwid"), priv);
                    m.put("nickname", rs.getString("nickname"));
                    m.put("last_heartbeat", rs.getTimestamp("last_heartbeat") == null ? null : String.valueOf(rs.getTimestamp("last_heartbeat")));
                    m.put("created_at", String.valueOf(rs.getTimestamp("created_at")));
                    m.put("expires_at", String.valueOf(rs.getTimestamp("expires_at")));
                    items.add(m);
                }
            } catch (Exception e) {
                ctx.json(ApiResponse.error("sessions load failed"));
                return;
            }
            ctx.json(ApiResponse.ok(items));
        });

        app.get("/api/v1/admin/anticheat/stats", ctx -> {
            verifyAdmin(ctx);
            Map<String, Object> out = new HashMap<>();
            String[] queries = {
                "SELECT COUNT(*) c FROM anticheat_detections",
                "SELECT COUNT(*) c FROM anticheat_detections WHERE created_at > DATE_SUB(CURRENT_TIMESTAMP, INTERVAL 24 HOUR)",
                "SELECT COUNT(*) c FROM anticheat_sessions WHERE expires_at > CURRENT_TIMESTAMP",
                "SELECT COUNT(*) c FROM anticheat_blacklist WHERE enabled = TRUE",
            };
            String[] keys = { "total_detections", "detections_24h", "active_sessions", "blacklist_count" };
            try (var c = com.pwp.core.db.DatabaseManager.getConnection()) {
                for (int i = 0; i < queries.length; i++) {
                    try (var ps = c.prepareStatement(queries[i]); var rs = ps.executeQuery()) {
                        out.put(keys[i], rs.next() ? rs.getLong(1) : 0L);
                    }
                }
            } catch (Exception e) {
                ctx.json(ApiResponse.error("stats failed"));
                return;
            }
            out.put("p5_enforce", CoreApplication.config.anticheat.p5Enforce);
            out.put("p5_enabled", CoreApplication.config.anticheat.p5Secret != null
                && !CoreApplication.config.anticheat.p5Secret.isEmpty());
            ctx.json(ApiResponse.ok(out));
        });

        app.get("/api/v1/admin/players", ctx -> {
            verifyAdmin(ctx);
            int limit = Math.min(parseInt(ctx.queryParam("limit"), 50), 200);
            int offset = Math.max(parseInt(ctx.queryParam("offset"), 0), 0);
            String q = ctx.queryParam("q");
            boolean priv = com.pwp.core.staff.PersonalFields.allowed(ctx);
            List<Map<String, Object>> items = new ArrayList<>();
            String sql = "SELECT p.uuid, nickname, login, role, is_banned, ban_reason, banned_until, last_ip, hwid, "
                + "first_join, last_join, s.until_1, s.until_2, s.until_3 FROM players p "
                + "LEFT JOIN player_support s ON s.uuid = p.uuid";
            if (q != null && !q.isEmpty()) {
                // поиск по логину — только с player.private: иначе подбором «LIKE» логин узнаётся по буквам
                sql += priv
                        ? " WHERE nickname LIKE ? ESCAPE '!' OR login LIKE ? ESCAPE '!' OR p.uuid LIKE ? ESCAPE '!'"
                        : " WHERE nickname LIKE ? ESCAPE '!' OR nickname LIKE ? ESCAPE '!' OR p.uuid LIKE ? ESCAPE '!'";
            }
            sql += " ORDER BY last_join DESC LIMIT ? OFFSET ?";
            try (var c = com.pwp.core.db.DatabaseManager.getConnection();
                 var ps = c.prepareStatement(sql)) {
                int idx = 1;
                if (q != null && !q.isEmpty()) {
                    // «%» и «_» в запросе — буквы, а не шаблон (иначе «_» находит всех)
                    String like = "%" + com.pwp.core.anticheat.AnticheatPolicy.escapeLike(q) + "%";
                    ps.setString(idx++, like);
                    ps.setString(idx++, like);
                    ps.setString(idx++, like);
                }
                ps.setInt(idx++, limit);
                ps.setInt(idx, offset);
                try (var rs = ps.executeQuery()) {
                    while (rs.next()) {
                        Map<String, Object> m = new HashMap<>();
                        m.put("uuid", rs.getString("uuid"));
                        m.put("nickname", rs.getString("nickname"));
                        // логин — половина учётных данных (вход по логину и паролю): как личные поля, только с player.private
                        com.pwp.core.staff.PersonalFields.put(m, "login", rs.getString("login"), priv);
                        m.put("role", rs.getString("role"));
                        boolean isBanned = rs.getBoolean("is_banned");
                        java.sql.Timestamp until = rs.getTimestamp("banned_until");
                        if (isBanned && until != null && until.before(new java.util.Date())) {
                            // истёкший временный бан — снимаем и показываем как не забанен
                            try {
                                PlayerRepository.setBan(rs.getString("uuid"), false, null);
                                isBanned = false;
                            } catch (Exception ignored) { log.warn("AdminController.AdminController: исключение", ignored); }
                        }
                        m.put("is_banned", isBanned);
                        m.put("ban_reason", isBanned ? rs.getString("ban_reason") : null);
                        // IP и HWID — только с правом player.private, как в карточке (помощнику и модератору — нет)
                        com.pwp.core.staff.PersonalFields.put(m, "last_ip", rs.getString("last_ip"), priv);
                        com.pwp.core.staff.PersonalFields.put(m, "hwid", rs.getString("hwid"), priv);
                        m.put("support_tier", com.pwp.api.support.SupportRules.tier(
                                new long[] {rs.getLong("until_1"), rs.getLong("until_2"), rs.getLong("until_3")},
                                System.currentTimeMillis()));
                        m.put("first_join", rs.getTimestamp("first_join") == null ? null : String.valueOf(rs.getTimestamp("first_join")));
                        m.put("last_join", rs.getTimestamp("last_join") == null ? null : String.valueOf(rs.getTimestamp("last_join")));
                        items.add(m);
                    }
                }
            } catch (Exception e) {
                ctx.json(ApiResponse.error("players load failed"));
                return;
            }
            ctx.json(ApiResponse.ok(items));
        });

        // ── Карточка игрока для веб-модерации: роль, бан, HWID, поддержка, игра сейчас, счётчики
        //    античита. Списки (наказания, жалобы, баги, детекты, кадры) — свои эндпоинты. ──
        app.get("/api/v1/admin/player/{uuid}/card", ctx -> {
            verifyAdmin(ctx);
            String uuid = ctx.pathParam("uuid").trim();
            Map<String, Object> m = new HashMap<>();
            try (var c = com.pwp.core.db.DatabaseManager.getConnection()) {
                String hwid = null;
                try (var ps = c.prepareStatement("SELECT uuid, nickname, login, role, is_banned, ban_reason, banned_until, "
                        + "hwid, first_join, last_join FROM players WHERE uuid = ?")) {
                    ps.setString(1, uuid);
                    try (var rs = ps.executeQuery()) {
                        if (!rs.next()) { ctx.status(404).json(ApiResponse.error("player not found")); return; }
                        hwid = rs.getString("hwid");
                        m.put("uuid", rs.getString("uuid"));
                        m.put("nickname", rs.getString("nickname"));
                        // логин — половина учётных данных: только с player.private (как hwid ниже)
                        com.pwp.core.staff.PersonalFields.put(m, "login", rs.getString("login"), com.pwp.core.staff.PersonalFields.allowed(ctx));
                        m.put("role", rs.getString("role"));
                        m.put("is_banned", rs.getBoolean("is_banned"));
                        m.put("ban_reason", rs.getString("ban_reason"));
                        m.put("banned_until", rs.getTimestamp("banned_until") == null ? null : String.valueOf(rs.getTimestamp("banned_until")));
                        com.pwp.core.staff.PersonalFields.put(m, "hwid", hwid, com.pwp.core.staff.PersonalFields.allowed(ctx));
                        m.put("first_join", rs.getTimestamp("first_join") == null ? null : String.valueOf(rs.getTimestamp("first_join")));
                        m.put("last_join", rs.getTimestamp("last_join") == null ? null : String.valueOf(rs.getTimestamp("last_join")));
                    }
                }
                // «Поддержка PWP»: срок и стаж (docs/SUPPORT.md)
                com.pwp.api.support.SupportRules.State sup = com.pwp.core.support.SupportRepository.get(uuid);
                long nowMs = System.currentTimeMillis();
                m.put("support", Map.of(
                        "until", sup.untilMs(),
                        "untils", new long[] {sup.until1(), sup.until2(), sup.until3()},
                        "tier", sup.tier(nowMs),
                        "active", sup.active(nowMs),
                        "daysLeft", com.pwp.api.support.SupportRules.daysLeft(sup.untilMs(), nowMs),
                        "months", sup.months()));
                boolean hwidBanned = false;
                if (hwid != null && !hwid.isEmpty()) {
                    try (var ps = c.prepareStatement("SELECT 1 FROM hwid_bans WHERE hwid = ? "
                            + "AND (banned_until IS NULL OR banned_until > CURRENT_TIMESTAMP) LIMIT 1")) {
                        ps.setString(1, hwid);
                        try (var rs = ps.executeQuery()) { hwidBanned = rs.next(); }
                    }
                }
                m.put("hwid_banned", hwidBanned);
                try (var ps = c.prepareStatement("SELECT COUNT(*), SUM(CASE WHEN verdict IS NULL THEN 1 ELSE 0 END) "
                        + "FROM anticheat_detections WHERE player_uuid = ? AND type <> 'agent-alive'")) {
                    ps.setString(1, uuid);
                    try (var rs = ps.executeQuery()) {
                        rs.next();
                        m.put("detections", rs.getLong(1));
                        m.put("detections_open", rs.getLong(2));
                    }
                }
                try (var ps = c.prepareStatement("SELECT COUNT(*) FROM anticheat_screenshots WHERE player_uuid = ?")) {
                    ps.setString(1, uuid);
                    try (var rs = ps.executeQuery()) { rs.next(); m.put("screenshots", rs.getLong(1)); }
                }
            } catch (Exception e) {
                log.warn("player card failed", e);
                ctx.json(ApiResponse.error("player card failed"));
                return;
            }
            m.put("in_game", hasLiveSession(uuid));
            // проверен ли аккаунт (Telegram 1 к 1, AccountTrust) — номер Telegram не уходит
            try {
                m.put("verified", PlayerRepository.isVerified(uuid));
            } catch (Exception e) {
                log.warn("player card: verified", e);
            }
            // «Связанные аккаунты» (мультиаккаунт) — право как у остального античита
            if (com.pwp.core.staff.StaffAccess.has(ctx, com.pwp.api.security.StaffPerm.ANTICHEAT_VIEW)) {
                try {
                    m.put("linked_accounts", com.pwp.core.auth.MultiAccounts.linked(uuid));
                } catch (Exception e) {
                    log.warn("player card: linked accounts", e);
                }
            }
            ctx.json(ApiResponse.ok(m));
        });

        // «Связанные аккаунты» отдельно — для веб-модерации (StaffRoutes: GET anticheat/* — anticheat.view)
        app.get("/api/v1/admin/anticheat/linked/{uuid}", ctx -> {
            verifyAdmin(ctx);
            String uuid = com.pwp.core.auth.LoginGuard.uuid(ctx.pathParam("uuid"));
            if (uuid == null) { ctx.json(ApiResponse.error("bad uuid")); return; }
            ctx.json(ApiResponse.ok(com.pwp.core.auth.MultiAccounts.linked(uuid)));
        });

        // исключение «один компьютер на двоих» на пару аккаунт–устройство (StaffRoutes: POST anticheat/* —
        // anticheat.manage); причина обязательна, запись — в player_logs (и в журнал действий игры, если из F6)
        app.post("/api/v1/admin/anticheat/multi-exemption", ctx -> {
            verifyAdmin(ctx);
            com.google.gson.JsonObject o = com.google.gson.JsonParser.parseString(ctx.body()).getAsJsonObject();
            String uuid = com.pwp.core.auth.LoginGuard.uuid(o.has("uuid") ? o.get("uuid").getAsString() : "");
            String reason = o.has("reason") ? o.get("reason").getAsString().trim() : "";
            String hwid = o.has("hwid") ? o.get("hwid").getAsString().trim() : "";
            if (uuid == null || PlayerRepository.findByUuid(uuid) == null) { ctx.json(ApiResponse.error("player not found")); return; }
            if (reason.isEmpty() || reason.length() > 200) { ctx.json(ApiResponse.error("reason required")); return; }
            if (hwid.isEmpty()) hwid = com.pwp.core.auth.MultiAccounts.lastDevice(uuid); // устройство, с которого входит
            if (hwid.isEmpty() || hwid.length() > 64) { ctx.json(ApiResponse.error("device unknown")); return; }
            String by = adminName(ctx);
            com.pwp.core.auth.MultiAccounts.exempt(uuid, hwid, reason, by == null ? "" : by);
            PlayerRepository.log(uuid, "multiaccount_exemption", com.pwp.core.auth.ClientIp.of(ctx), "by " + by + ": " + reason);
            ctx.json(ApiResponse.ok("exemption granted"));
        });
    }

    /** Кто действует (для аудита): uuid модератора-сессии или «api-key». */
    private static String adminName(io.javalin.http.Context ctx) {
        return adminName(ctx, null);
    }

    /**
     * uuid исполнителя для колонок аудита с внешним ключом на {@code players}: у сессии — её админ (проверен
     * {@link #verifyAdmin}); по API-ключу (бот) — uuid из тела, только если это существующий admin/owner, иначе null.
     * Раньше любой вызов по ключу мог записать в журнал чужого «исполнителя».
     */
    static String actorUuid(io.javalin.http.Context ctx, String claimed) throws java.sql.SQLException {
        String session = ctx.attribute("adminUuid");
        if (session != null) return session;
        if (claimed == null || claimed.isBlank()) return null;
        Player p = PlayerRepository.findByUuid(claimed.trim());
        if (p == null || p.role == null) return null;
        return p.role.equalsIgnoreCase("admin") || p.role.equalsIgnoreCase("owner") ? p.uuid : null;
    }

    /**
     * То же, с подписью из тела запроса ({@code by}) для вызовов по API-ключу (веб-модерация,
     * боты): «key:<подпись>». У сессии подпись не нужна — её uuid уже известен.
     */
    private static String adminName(io.javalin.http.Context ctx, String by) {
        String uuid = ctx.attribute("adminUuid");
        if (uuid != null) return uuid;
        if (by == null || by.isBlank()) return "api-key";
        String b = by.trim().replaceAll("[^\\p{L}\\p{N}_ .-]", "");
        return "key:" + (b.length() > 32 ? b.substring(0, 32) : b);
    }

    /** Игра игрока сейчас запущена: сессия античита с heartbeat за последние 3 минуты. */
    private static boolean hasLiveSession(String uuid) {
        try (var c = com.pwp.core.db.DatabaseManager.getConnection();
             var ps = c.prepareStatement("SELECT 1 FROM anticheat_sessions WHERE player_uuid = ? AND revoked = 0 "
                 + "AND last_heartbeat > DATE_SUB(CURRENT_TIMESTAMP, INTERVAL 3 MINUTE) LIMIT 1")) {
            ps.setString(1, uuid);
            try (var rs = ps.executeQuery()) { return rs.next(); }
        } catch (Exception e) {
            log.warn("live session check failed", e);
            return false;
        }
    }

    public static void verifyAdmin(io.javalin.http.Context ctx) {
        String ip = com.pwp.core.auth.ClientIp.of(ctx);
        if (com.pwp.core.auth.AuthMiddleware.adminBlocked(ip)) {
            throw new io.javalin.http.TooManyRequestsResponse("too many failed attempts");
        }
        try {
            verifyAdminToken(ctx);
        } catch (io.javalin.http.UnauthorizedResponse e) {
            com.pwp.core.auth.AuthMiddleware.adminFailed(ip);
            throw e;
        }
    }

    private static void verifyAdminToken(io.javalin.http.Context ctx) {
        String authHeader = ctx.header("Authorization");
        if (authHeader == null || !authHeader.startsWith("Bearer ")) {
            throw new io.javalin.http.UnauthorizedResponse("Missing or invalid Authorization header");
        }
        String token = authHeader.substring("Bearer ".length());

        // Сессия персонала (сайт, лаунчер): пускает по праву маршрута (StaffRoutes), не только admin/owner —
        // помощник и модератор видят на сайте свою часть (docs/STAFF_PLAN.md).
        try {
            String playerUuid = PlayerRepository.findSessionPlayer(token);
            if (playerUuid != null) {
                Player admin = PlayerRepository.findByUuid(playerUuid);
                com.pwp.api.security.AccessLevel role = admin == null
                        ? com.pwp.api.security.AccessLevel.PLAYER
                        : com.pwp.api.security.AccessLevel.fromRole(admin.role);
                if (!role.isStaff()) {
                    throw new io.javalin.http.UnauthorizedResponse("not staff");
                }
                ctx.attribute("adminUuid", playerUuid);
                ctx.attribute(com.pwp.core.staff.StaffAccess.ROLE_ATTR, role);
                com.pwp.core.staff.StaffRoutes.Need need =
                        com.pwp.core.staff.StaffRoutes.of(ctx.method().name(), ctx.path());
                if (!need.allows(role, com.pwp.api.security.StaffPermTable.current())) {
                    // нет права — 403 (не 401: в счётчик неудачных входов не идёт)
                    throw new io.javalin.http.ForbiddenResponse("forbidden: " + need.describe());
                }
                return;
            }
        } catch (java.sql.SQLException e) {
            throw new io.javalin.http.UnauthorizedResponse("admin verification failed");
        }

        // Ключ API (игровые серверы, боты, пульт): право человека проверил сам сервер
        if (CoreApplication.config != null
                && com.pwp.core.auth.AuthMiddleware.isApiKey(token, CoreApplication.config.api.keys)) {
            ctx.attribute(com.pwp.core.staff.StaffAccess.ROLE_ATTR, com.pwp.api.security.AccessLevel.OWNER);
            return;
        }

        throw new io.javalin.http.UnauthorizedResponse("unauthorized");
    }

    private static String maskEmail(String email) {
        if (email == null || !email.contains("@")) return email;
        String[] parts = email.split("@"); String local = parts[0]; String domain = parts[1];
        if (local.length() <= 2) return local.charAt(0) + "***@" + domain;
        return local.charAt(0) + "***" + local.charAt(local.length() - 1) + "@" + domain;
    }

    private static int parseInt(String s, int def) {
        try { return Integer.parseInt(s); } catch (Exception e) { return def; }
    }

    /** Банит HWID и IP игрока (как /pwpban), чтобы бан работал на всех его устройствах. */
    private static void banDevice(String uuid, String reason, String expiresClause) {
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement("SELECT hwid, last_ip FROM players WHERE uuid = ?")) {
            ps.setString(1, uuid);
            String hwid = null, lastIp = null;
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    hwid = rs.getString("hwid");
                    lastIp = rs.getString("last_ip");
                }
            }
            if (hwid != null && !hwid.isEmpty()) {
                try (PreparedStatement ins = c.prepareStatement(
                    "INSERT IGNORE INTO hwid_bans (hwid, reason, banned_until, created_at) VALUES (?, ?, " + expiresClause + ", NOW())")) {
                    ins.setString(1, hwid);
                    ins.setString(2, reason);
                    ins.executeUpdate();
                }
            }
            if (lastIp != null && !lastIp.isEmpty()) {
                try (PreparedStatement ins = c.prepareStatement(
                    "INSERT INTO ip_blocks (ip, blocked_until, reason) VALUES (?, " + expiresClause + ", ?)")) {
                    ins.setString(1, lastIp);
                    ins.setString(2, reason);
                    ins.executeUpdate();
                }
            }
        } catch (Exception e) {
            log.error("device ban failed for {}: {}", uuid, e.getMessage());
        }
    }

    public static class FindUserReq { public String query; }
    public static class BanReq { public String uuid; public String reason; public String duration; public String category; }
    public static class ReqUuid { public String uuid; }
    public static class SetRoleReq { public String uuid; public String role; }
    public static class ResolveResetReq { public int resetId; public String adminUuid; public String status; }
    public static class BroadcastReq { public String adminUuid; public String message; }
    public static class DeleteAccountReq { public String uuid; public long telegramId; }
    public static class VerdictReq { public String verdict; public String by; }
    public static class ShotRequestReq { public String uuid; public String reason; public String by; }
    public static class SigReq { public String kind; public String pattern; public String matchType; public String hash; public int severity; }
}
