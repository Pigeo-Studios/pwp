package com.pwp.core.api;

import com.pwp.core.CoreApplication;
import com.pwp.core.db.DatabaseManager;
import com.pwp.core.db.PlayerRepository;
import com.pwp.core.model.Player;
import com.pwp.core.model.ApiResponse;
import io.javalin.Javalin;
import org.mindrot.jbcrypt.BCrypt;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

public class AuthController {

    private static final Logger log = LoggerFactory.getLogger(AuthController.class);
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Pattern EMAIL_PATTERN = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");
    private static final ConcurrentHashMap<String, RateBucket> loginBuckets = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, RateBucket> resetBuckets = new ConcurrentHashMap<>();

    public AuthController(Javalin app, CoreApplication.Config config) {

        // ── Check availability (rate-limited) ─────────────
        app.get("/api/v1/auth/check-login", ctx -> {
            checkRateLimit(com.pwp.core.auth.ClientIp.of(ctx), "check", 30, config);
            String login = ctx.queryParam("login");
            String nickErr = com.pwp.core.auth.AccountRules.nickError(login);
            if (nickErr != null) {
                ctx.json(ApiResponse.ok(Map.of("available", false, "error", nickErr))); return;
            }
            // ник занят в любом виде — и аккаунтом, и строкой игрока без пароля (привязки к чужому нику нет)
            boolean taken = PlayerRepository.findByLogin(login) != null || PlayerRepository.findByNickname(login) != null;
            ctx.json(ApiResponse.ok(Map.of("available", !taken)));
        });

        app.get("/api/v1/auth/check-email", ctx -> {
            checkRateLimit(com.pwp.core.auth.ClientIp.of(ctx), "check", 30, config);
            String email = ctx.queryParam("email");
            boolean taken = email != null && PlayerRepository.findByEmail(email) != null;
            ctx.json(ApiResponse.ok(Map.of("available", !taken)));
        });

        // ── Register ──────────────────────────────────────
        app.post("/api/v1/auth/register", ctx -> {
            // Только бот регистрации (API-ключ, AccessPolicy.SERVER_ONLY). Логин = ник в игре (AccountRules);
            // e-mail необязателен (у старых аккаунтов остаётся); acceptPrivacy — согласие в том же запросе.
            RegisterReq req = ctx.bodyAsClass(RegisterReq.class);
            String nickErr = com.pwp.core.auth.AccountRules.nickError(req.login);
            if (nickErr != null) {
                ctx.json(ApiResponse.error(nickErr)); return;
            }
            String passErr = com.pwp.core.auth.AccountRules.passwordError(req.password, req.login);
            if (passErr != null) {
                ctx.json(ApiResponse.error(passErr)); return;
            }
            String email = req.email == null || req.email.isBlank() ? null : req.email.trim();
            if (email != null && !EMAIL_PATTERN.matcher(email).matches()) {
                ctx.json(ApiResponse.error("invalid email format")); return;
            }
            if (req.telegramId <= 0) {
                ctx.json(ApiResponse.error("telegram_id is required")); return;
            }
            if (PlayerRepository.findByTelegramId(req.telegramId) != null) {
                ctx.json(ApiResponse.error("telegram account already registered")); return;
            }
            if (PlayerRepository.findByLogin(req.login) != null || PlayerRepository.findByNickname(req.login) != null) {
                ctx.json(ApiResponse.error("login already taken")); return;
            }
            if (email != null && PlayerRepository.findByEmail(email) != null) {
                ctx.json(ApiResponse.error("email already registered")); return;
            }

            String hash = BCrypt.hashpw(req.password, BCrypt.gensalt(12));
            // новый uuid всегда; ник, занятый между проверкой и записью, — тоже «занят»
            Player pl = PlayerRepository.register(UUID.randomUUID().toString(), req.login, req.login, email, hash, req.telegramId);
            if (pl == null) {
                ctx.json(ApiResponse.error("login already taken")); return;
            }
            if (req.acceptPrivacy) PlayerRepository.acceptPrivacy(pl.uuid);
            PlayerRepository.log(pl.uuid, "register", com.pwp.core.auth.ClientIp.of(ctx), "registered via telegram");
            ctx.json(ApiResponse.ok(Map.of("uuid", pl.uuid, "login", req.login)));
        });

        // ── Новый пароль из Telegram-бота (только API-ключ бота) ──
        // Хозяин аккаунта — тот, к чьему Telegram он привязан (на этом держится вся регистрация), поэтому старый
        // пароль и одобрение админа не нужны. revokeSessions — «в аккаунт зашёл не я»: выйти из всех лаунчеров.
        app.post("/api/v1/auth/tg/set-password", ctx -> {
            TgSetPasswordReq req = ctx.bodyAsClass(TgSetPasswordReq.class);
            if (req.telegramId <= 0) {
                ctx.json(ApiResponse.error("telegram_id is required")); return;
            }
            Player pl = PlayerRepository.findByTelegramId(req.telegramId);
            if (pl == null) {
                ctx.json(ApiResponse.error("player not found")); return;
            }
            String passErr = com.pwp.core.auth.AccountRules.passwordError(req.newPassword, pl.nickname);
            if (passErr != null) {
                ctx.json(ApiResponse.error(passErr)); return;
            }
            PlayerRepository.updatePassword(pl.uuid, BCrypt.hashpw(req.newPassword, BCrypt.gensalt(12)));
            if (req.revokeSessions) {
                PlayerRepository.deleteSessionsByUuid(pl.uuid);
                PlayerRepository.revokeAllForAccount(pl.accountId);
            }
            PlayerRepository.log(pl.uuid, "tg_set_password", com.pwp.core.auth.ClientIp.of(ctx),
                    req.revokeSessions ? "new password via telegram, sessions revoked" : "new password via telegram");
            ctx.json(ApiResponse.ok(Map.of("login", pl.login == null ? pl.nickname : pl.login)));
        });

        // ── Accept Privacy Policy ─────────────────────────
        app.post("/api/v1/auth/accept-privacy", ctx -> {
            ReqUuid req = ctx.bodyAsClass(ReqUuid.class);
            Player pl = PlayerRepository.findByUuid(req.uuid);
            if (pl == null) {
                ctx.json(ApiResponse.error("player not found")); return;
            }
            PlayerRepository.acceptPrivacy(req.uuid);
            PlayerRepository.log(req.uuid, "accept_privacy", com.pwp.core.auth.ClientIp.of(ctx), null);
            ctx.json(ApiResponse.ok("ok"));
        });

        // ── Login (rate-limited per IP) ──────────────────
        app.post("/api/v1/auth/login", ctx -> {
            checkRateLimit(com.pwp.core.auth.ClientIp.of(ctx), "login", 10, config);
            LoginReq req = ctx.bodyAsClass(LoginReq.class);
            if (req.login == null || req.password == null) {
                ctx.json(ApiResponse.error("login and password required")); return;
            }
            Player pl = PlayerRepository.findByLogin(req.login);
            // перебор по аккаунту (не только по IP): несуществующий логин считается так же — ответ не отличается
            String lockKey = lockKey(pl, req.login);
            if (lockedOut(ctx, lockKey)) return;
            if (pl == null || pl.passwordHash == null || !BCrypt.checkpw(req.password, pl.passwordHash)) {
                failed(lockKey, pl);
                ctx.json(ApiResponse.error("invalid login or password")); return;
            }
            succeeded(lockKey);
            // Бан — после пароля: причину и срок видит только владелец аккаунта
            if (pl.isBanned) {
                ctx.json(banned(pl)); return;
            }
            if (!pl.privacyPolicyAccepted) {
                ctx.json(ApiResponse.error("privacy policy not accepted")); return;
            }

            String clientIp = com.pwp.core.auth.ClientIp.of(ctx);
            boolean needs2fa = pl.launcher2faEnabled && !PlayerRepository.isIpTrusted(pl.uuid, clientIp);

            if (needs2fa) {
                String code = PlayerRepository.create2faCode(pl.uuid, clientIp);
                PlayerRepository.log(pl.uuid, "2fa_sent", clientIp, "2fa code sent"); // сам код в лог НЕ пишем
                send2faToTelegram(pl.telegramId, code);
                // telegram_id наружу не отдаём: лаунчеру и сайту нужен только uuid для verify-2fa, а это личные данные
                ctx.json(ApiResponse.ok(Map.of("2fa_required", true, "uuid", pl.uuid)));
            } else {
                String accessToken = PlayerRepository.generateTokenPart();
                String refreshToken = PlayerRepository.generateTokenPart();
                String sessionKey = PlayerRepository.generateSessionKey();
                String hmacSecret = generateHmacSecret();
                PlayerRepository.createSessionV2(pl.uuid, accessToken, refreshToken, sessionKey, clientIp, hmacSecret);
                String authToken = PlayerRepository.createAuthToken(pl.accountId);
                PlayerRepository.trustIp(pl.uuid, clientIp);
                PlayerRepository.updateLastLogin(pl.uuid, clientIp);
                PlayerRepository.log(pl.uuid, "login", clientIp, "login from ip");
                java.util.Map<String, Object> resp = new java.util.HashMap<>();
                resp.put("authToken", authToken);
                resp.put("access_token", accessToken);
                resp.put("refresh_token", refreshToken);
                resp.put("session_key", sessionKey);
                resp.put("hmac_secret", hmacSecret);
                resp.put("expiresIn", 604800);
                resp.put("accountId", pl.accountId);
                resp.put("uuid", pl.uuid);
                resp.put("login", pl.login);
                resp.put("nickname", pl.nickname);
                resp.put("role", pl.role);
                ctx.json(ApiResponse.ok(resp));
            }
        });

        // ── Verify 2FA (rate-limited) ────────────────────
        app.post("/api/v1/auth/verify-2fa", ctx -> {
            checkRateLimit(com.pwp.core.auth.ClientIp.of(ctx), "2fa", 10, config);
            Verify2faReq req = ctx.bodyAsClass(Verify2faReq.class);
            if (req.uuid == null || req.code == null) {
                ctx.json(ApiResponse.error("uuid and code required")); return;
            }
            // код из 6 цифр: кроме лимита по IP — лимит по аккаунту, иначе перебор с разных адресов
            checkRateLimit(req.uuid.toLowerCase(java.util.Locale.ROOT), "2fa-uuid", 5, config);
            if (!PlayerRepository.validate2faCode(req.uuid, req.code)) {
                ctx.json(ApiResponse.error("invalid or expired code")); return;
            }
            Player pl = PlayerRepository.findByUuid(req.uuid);
            if (pl == null || pl.isBanned) {
                ctx.json(ApiResponse.error("player not found or banned")); return;
            }
            String clientIp = com.pwp.core.auth.ClientIp.of(ctx);
            String accessToken = PlayerRepository.generateTokenPart();
            String refreshToken = PlayerRepository.generateTokenPart();
            String sessionKey = PlayerRepository.generateSessionKey();
            String hmacSecret = generateHmacSecret();
            PlayerRepository.createSessionV2(pl.uuid, accessToken, refreshToken, sessionKey, clientIp, hmacSecret);
            String authToken = PlayerRepository.createAuthToken(pl.accountId);
            PlayerRepository.trustIp(pl.uuid, clientIp);
            PlayerRepository.updateLastLogin(pl.uuid, clientIp);
            PlayerRepository.log(pl.uuid, "login_2fa", clientIp, "login via 2fa");
            java.util.Map<String, Object> resp = new java.util.HashMap<>();
            resp.put("authToken", authToken);
            resp.put("access_token", accessToken);
            resp.put("refresh_token", refreshToken);
            resp.put("session_key", sessionKey);
            resp.put("hmac_secret", hmacSecret);
            resp.put("expiresIn", 604800);
            resp.put("accountId", pl.accountId);
            resp.put("uuid", pl.uuid);
            resp.put("login", pl.login);
            resp.put("nickname", pl.nickname);
            resp.put("role", pl.role);
            ctx.json(ApiResponse.ok(resp));
        });

        // ── Confirm login from TG ─────────────────────────
        app.post("/api/v1/auth/confirm-login", ctx -> {
            ConfirmLoginReq req = ctx.bodyAsClass(ConfirmLoginReq.class);
            Player pl = PlayerRepository.findByTelegramId(req.telegramId);
            if (pl == null) {
                ctx.json(ApiResponse.error("player not found")); return;
            }
            String ip = req.ip != null ? req.ip : com.pwp.core.auth.ClientIp.of(ctx);
            PlayerRepository.trustIp(pl.uuid, ip);
            PlayerRepository.log(pl.uuid, "ip_confirmed", ip, "user confirmed IP via telegram");
            ctx.json(ApiResponse.ok("ip trusted"));
        });

        // ── Get profile (requires session token OR API key) ──
        app.get("/api/v1/auth/profile", ctx -> {
            String uuid = ctx.queryParam("uuid");
            String sessionToken = com.pwp.core.auth.AuthMiddleware.sessionToken(ctx);
            // Allow if valid session token for this UUID or if called with API key (admin/bot)
            if (sessionToken != null) {
                String found = PlayerRepository.findSessionPlayer(sessionToken);
                if (found == null || !found.equals(uuid)) {
                    ctx.json(ApiResponse.error("unauthorized")); return;
                }
            }
            // If no session token, rely on API key (already validated by AuthMiddleware)
            Player pl = PlayerRepository.findByUuid(uuid);
            if (pl == null) {
                ctx.json(ApiResponse.error("player not found")); return;
            }
            Map<String, Object> m = new HashMap<>();
            m.put("uuid", pl.uuid);
            m.put("login", pl.login);
            m.put("email", maskEmail(pl.email));
            m.put("nickname", pl.nickname);
            m.put("role", pl.role);
            m.put("registered_at", pl.firstJoin);
            m.put("last_login", pl.lastJoin);
            m.put("2fa_enabled", pl.launcher2faEnabled);
            m.put("privacy_accepted", pl.privacyPolicyAccepted);
            ctx.json(ApiResponse.ok(m));
        });

        app.get("/api/v1/auth/profile-by-tg", ctx -> {
            long tgId;
            try { tgId = Long.parseLong(ctx.queryParam("telegram_id")); }
            catch (Exception e) { ctx.json(ApiResponse.error("invalid telegram_id")); return; }
            Player pl = PlayerRepository.findByTelegramId(tgId);
            if (pl == null) {
                ctx.json(ApiResponse.error("player not found")); return;
            }
            Map<String, Object> m = new HashMap<>();
            m.put("uuid", pl.uuid);
            m.put("login", pl.login);
            m.put("email", maskEmail(pl.email));
            m.put("nickname", pl.nickname);
            m.put("role", pl.role);
            m.put("registered_at", pl.firstJoin);
            m.put("last_login", pl.lastJoin);
            m.put("2fa_enabled", pl.launcher2faEnabled);
            m.put("privacy_accepted", pl.privacyPolicyAccepted);
            ctx.json(ApiResponse.ok(m));
        });

        // ── Change password ───────────────────────────────
        app.post("/api/v1/auth/change-password", ctx -> {
            ChangePasswordReq req = ctx.bodyAsClass(ChangePasswordReq.class);
            if (req.uuid == null || req.oldPassword == null || req.newPassword == null) {
                ctx.json(ApiResponse.error("uuid, old_password and new_password required")); return;
            }
            Player pl = PlayerRepository.findByUuid(req.uuid);
            if (pl == null) {
                ctx.json(ApiResponse.error("player not found")); return;
            }
            // те же правила, что при регистрации (длина, не ник)
            String passErr = com.pwp.core.auth.AccountRules.passwordError(req.newPassword, pl.nickname);
            if (passErr != null) {
                ctx.json(ApiResponse.error(passErr)); return;
            }
            String lockKey = lockKey(pl, null);
            if (lockedOut(ctx, lockKey)) return;
            if (pl.passwordHash == null || !BCrypt.checkpw(req.oldPassword, pl.passwordHash)) {
                failed(lockKey, pl);
                ctx.json(ApiResponse.error("old password is incorrect")); return;
            }
            succeeded(lockKey);
            String newHash = BCrypt.hashpw(req.newPassword, BCrypt.gensalt(12));
            PlayerRepository.updatePassword(req.uuid, newHash);
            // остальные входы аккаунта закрываются: тот, кто знал старый пароль, выходит; текущая сессия остаётся
            int closed = PlayerRepository.deleteOtherSessions(req.uuid, com.pwp.core.auth.AuthMiddleware.sessionToken(ctx));
            PlayerRepository.revokeAllForAccount(pl.accountId);
            PlayerRepository.log(req.uuid, "change_password", com.pwp.core.auth.ClientIp.of(ctx),
                    "password changed, other sessions closed: " + closed);
            ctx.json(ApiResponse.ok("password changed"));
        });

        // ── Forgot password (rate-limited per UUID) ──────
        app.post("/api/v1/auth/forgot-password", ctx -> {
            ReqUuid req = ctx.bodyAsClass(ReqUuid.class);
            checkRateLimit("forgot_" + req.uuid, "forgot", 3, config);
            Player pl = PlayerRepository.findByUuid(req.uuid);
            if (pl == null) {
                ctx.json(ApiResponse.error("player not found")); return;
            }
            int rid = PlayerRepository.createResetRequest(req.uuid);
            PlayerRepository.log(req.uuid, "forgot_password", com.pwp.core.auth.ClientIp.of(ctx), "reset request #" + rid);
            ctx.json(ApiResponse.ok(Map.of("reset_id", rid, "status", "pending")));
        });

        // ── Set new password after reset (check approved request) ──
        app.post("/api/v1/auth/set-password-after-reset", ctx -> {
            try {
                SetPasswordReq req = ctx.bodyAsClass(SetPasswordReq.class);
                if (req.uuid == null || req.newPassword == null) {
                    ctx.json(ApiResponse.error("uuid and new_password required")); return;
                }
                // Только после ОДОБРЕНИЯ заявки администратором (pending/любые другие — нельзя)
                var approved = PlayerRepository.findApprovedReset(req.uuid);
                if (approved == null) {
                    ctx.json(ApiResponse.error("no approved reset request found")); return;
                }
                Player pl = PlayerRepository.findByUuid(req.uuid);
                if (pl == null) {
                    ctx.json(ApiResponse.error("player not found")); return;
                }
                String passErr = com.pwp.core.auth.AccountRules.passwordError(req.newPassword, pl.nickname);
                if (passErr != null) {
                    ctx.json(ApiResponse.error(passErr)); return;
                }
                String newHash = BCrypt.hashpw(req.newPassword, BCrypt.gensalt(12));
                PlayerRepository.updatePassword(req.uuid, newHash);
                // пароль сброшен — значит, старый мог быть у чужого: закрываются все входы
                PlayerRepository.deleteSessionsByUuid(req.uuid);
                PlayerRepository.revokeAllForAccount(pl.accountId);
                PlayerRepository.markResetUsed(approved.id);
                PlayerRepository.log(req.uuid, "reset_password_set", com.pwp.core.auth.ClientIp.of(ctx), "new password set after reset approval");
                ctx.json(ApiResponse.ok("password updated"));
            } catch (Exception e) {
                ctx.json(ApiResponse.internal("AuthController", e));
            }
        });

        // ── Toggle 2FA ────────────────────────────────────
        app.post("/api/v1/auth/toggle-2fa", ctx -> {
            Toggle2faReq req = ctx.bodyAsClass(Toggle2faReq.class);
            Player pl = PlayerRepository.findByUuid(req.uuid);
            if (pl == null) {
                ctx.json(ApiResponse.error("player not found")); return;
            }
            PlayerRepository.toggle2fa(req.uuid, req.enabled);
            PlayerRepository.log(req.uuid, "toggle_2fa", com.pwp.core.auth.ClientIp.of(ctx), "2fa: " + req.enabled);
            ctx.json(ApiResponse.ok("2fa " + (req.enabled ? "enabled" : "disabled")));
        });

        // ── Link telegram to existing account ────────────
        app.post("/api/v1/auth/link-telegram", ctx -> {
            LinkTelegramReq req = ctx.bodyAsClass(LinkTelegramReq.class);
            if (req.login == null || req.password == null || req.telegramId == 0) {
                ctx.json(ApiResponse.error("login, password and telegram_id required")); return;
            }
            // проверка пароля: лимит по логину и по Telegram (ключ бота лимит по IP не проходит — иначе перебор)
            checkRateLimit(req.login.toLowerCase(java.util.Locale.ROOT), "link-tg-login", 5, config);
            checkRateLimit(String.valueOf(req.telegramId), "link-tg-id", 10, config);
            Player pl = PlayerRepository.findByLogin(req.login);
            String lockKey = lockKey(pl, req.login);
            if (lockedOut(ctx, lockKey)) return;
            if (pl == null || pl.passwordHash == null || !BCrypt.checkpw(req.password, pl.passwordHash)) {
                failed(lockKey, pl);
                ctx.json(ApiResponse.error("invalid login or password")); return;
            }
            succeeded(lockKey);
            // Check if telegram already linked to another account
            Player existing = PlayerRepository.findByTelegramId(req.telegramId);
            if (existing != null && !existing.uuid.equals(pl.uuid)) {
                ctx.json(ApiResponse.error("telegram already linked to another account")); return;
            }
            String sql = "UPDATE players SET telegram_id = ? WHERE uuid = ?";
            try (var c = com.pwp.core.db.DatabaseManager.getConnection();
                 var ps = c.prepareStatement(sql)) {
                ps.setLong(1, req.telegramId);
                ps.setString(2, pl.uuid);
                ps.executeUpdate();
            } catch (Exception e) {
                ctx.json(ApiResponse.error("link failed")); return;
            }
            PlayerRepository.log(pl.uuid, "link_telegram", com.pwp.core.auth.ClientIp.of(ctx), "telegram linked via login");
            ctx.json(ApiResponse.ok(Map.of("uuid", pl.uuid, "login", pl.login, "role", pl.role)));
        });

        // ── Unlink telegram from account ──────────────────
        app.post("/api/v1/auth/unlink-telegram", ctx -> {
            UnlinkTelegramReq req = ctx.bodyAsClass(UnlinkTelegramReq.class);
            if (req.uuid == null || req.telegramId == 0) {
                ctx.json(ApiResponse.error("uuid and telegram_id required")); return;
            }
            Player pl = PlayerRepository.findByUuid(req.uuid);
            if (pl == null || !Long.valueOf(req.telegramId).equals(pl.telegramId)) {
                ctx.json(ApiResponse.error("account not found or telegram mismatch")); return;
            }
            String sql = "UPDATE players SET telegram_id = NULL WHERE uuid = ?";
            try (var c = com.pwp.core.db.DatabaseManager.getConnection();
                 var ps = c.prepareStatement(sql)) {
                ps.setString(1, req.uuid);
                ps.executeUpdate();
            } catch (Exception e) {
                ctx.json(ApiResponse.error("unlink failed")); return;
            }
            PlayerRepository.log(req.uuid, "unlink_telegram", com.pwp.core.auth.ClientIp.of(ctx), "telegram unlinked");
            ctx.json(ApiResponse.ok("unlinked"));
        });

        // ── Validate session ──────────────────────────────
        app.get("/api/v1/auth/validate-session", ctx -> {
            // токен — заголовком X-PWP-Access (из адреса не принимается)
            String token = com.pwp.core.auth.AuthMiddleware.sessionToken(ctx);
            if (token == null) {
                ctx.json(ApiResponse.error("token required")); return;
            }
            String playerUuid = PlayerRepository.findSessionPlayer(token);
            if (playerUuid == null) {
                ctx.json(ApiResponse.error("invalid or expired session")); return;
            }
            Player pl = PlayerRepository.findByUuid(playerUuid);
            ctx.json(ApiResponse.ok(Map.of("valid", true, "uuid", pl.uuid, "login", pl.login, "role", pl.role, "is_banned", pl.isBanned)));
        });

        // ── Refresh session ───────────────────────────────
        app.post("/api/v1/auth/refresh", ctx -> {
            RefreshReq req = ctx.bodyAsClass(RefreshReq.class);
            if (req.refreshToken == null) {
                ctx.json(ApiResponse.error("refresh_token required")); return;
            }
            try {
                String newAccess = PlayerRepository.generateTokenPart();
                String newRefresh = PlayerRepository.generateTokenPart();
                String newKey = PlayerRepository.generateSessionKey();
                String newHmacSecret = generateHmacSecret();
                boolean ok = PlayerRepository.refreshSession(req.refreshToken, newAccess, newRefresh, newKey, newHmacSecret);
                if (!ok) {
                    ctx.json(ApiResponse.error("invalid or expired refresh token")); return;
                }
                ctx.json(ApiResponse.ok(Map.of(
                    "session_key", newKey,
                    "access_token", newAccess,
                    "refresh_token", newRefresh,
                    "hmac_secret", newHmacSecret
                )));
            } catch (Exception e) {
                ctx.json(ApiResponse.internal("AuthController", e));
            }
        });

        // ── Heartbeat ──────────────────────────────────────
        app.post("/api/v1/auth/heartbeat", ctx -> {
            HeartbeatReq req = ctx.bodyAsClass(HeartbeatReq.class);
            if (req.accessToken == null) {
                ctx.json(ApiResponse.error("access_token required")); return;
            }
            try {
                String uuid = PlayerRepository.findUuidByAccessToken(req.accessToken);
                if (uuid == null) {
                    ctx.json(ApiResponse.error("invalid or expired session")); return;
                }
                // Check HWID if provided
                if (req.hwid != null && !req.hwid.isEmpty()) {
                    Player pl = PlayerRepository.findByUuid(uuid);
                    if (pl != null && pl.hwid != null && !pl.hwid.equals(req.hwid)) {
                        ctx.json(ApiResponse.ok(Map.of(
                            "hwid_changed", true,
                            "message", "HWID changed, need re-verification"
                        )));
                        return;
                    }
                }
                PlayerRepository.updateHeartbeat(req.accessToken);
                PlayerRepository.log(uuid, "heartbeat", com.pwp.core.auth.ClientIp.of(ctx), null);
                ctx.json(ApiResponse.ok(Map.of("extended", true, "expires_in", 30)));
            } catch (Exception e) {
                ctx.json(ApiResponse.error("heartbeat failed"));
            }
        });

        // ── Revoke sessions (logout everywhere) ───────────
        app.post("/api/v1/auth/revoke-sessions", ctx -> {
            RevokeReq req = ctx.bodyAsClass(RevokeReq.class);
            if (req.accessToken == null) {
                ctx.json(ApiResponse.error("access_token required")); return;
            }
            try {
                String uuid = PlayerRepository.findUuidByAccessToken(req.accessToken);
                if (uuid != null) {
                    PlayerRepository.deleteSessionsByUuid(uuid);
                    PlayerRepository.log(uuid, "revoke_sessions", com.pwp.core.auth.ClientIp.of(ctx), "all sessions revoked");
                }
                ctx.json(ApiResponse.ok("sessions revoked"));
            } catch (Exception e) {
                ctx.json(ApiResponse.error("revoke failed"));
            }
        });

        // ── Verify auth token (server-to-server) ─────────
        app.post("/api/v1/auth/verify", ctx -> {
            VerifyTokenReq req = ctx.bodyAsClass(VerifyTokenReq.class);
            if (req.token == null) {
                ctx.json(ApiResponse.error("token required")); return;
            }
            Player pl = PlayerRepository.findByAuthToken(req.token);
            if (pl == null) {
                ctx.json(ApiResponse.error("INVALID_TOKEN")); return;
            }
            if (pl.isBanned) {
                ctx.json(ApiResponse.error("ACCOUNT_BANNED")); return;
            }
            ctx.json(ApiResponse.ok(Map.of(
                "valid", true,
                "accountId", pl.accountId,
                "uuid", pl.uuid,
                "nickname", pl.nickname,
                "role", pl.role
            )));
        });

        // ── Logout (revoke token) ─────────────────────────
        app.post("/api/v1/auth/logout", ctx -> {
            LogoutReq req = ctx.bodyAsClass(LogoutReq.class);
            if (req.token == null) {
                ctx.json(ApiResponse.error("token required")); return;
            }
            PlayerRepository.revokeToken(req.token);
            ctx.json(ApiResponse.ok("logged out"));
        });

        // ── Send 2FA (internal, no code in response) ─────
        app.post("/api/v1/auth/send-2fa", ctx -> {
            Send2faReq req = ctx.bodyAsClass(Send2faReq.class);
            Player pl = PlayerRepository.findByUuid(req.uuid);
            if (pl == null) {
                ctx.json(ApiResponse.error("player not found")); return;
            }
            if (pl.telegramId == null) {
                ctx.json(ApiResponse.error("no telegram linked")); return;
            }
            String code = PlayerRepository.create2faCode(pl.uuid, com.pwp.core.auth.ClientIp.of(ctx));
            PlayerRepository.log(pl.uuid, "2fa_external", com.pwp.core.auth.ClientIp.of(ctx), "2fa sent externally");
            send2faToTelegram(pl.telegramId, code);
            ctx.json(ApiResponse.ok(Map.of("sent", true)));
        });


    }

    private static volatile long lastLoginCleanup = 0;

    private static void checkRateLimit(String key, String prefix, int max, CoreApplication.Config cfg) {
        long now = System.currentTimeMillis();
        if (now - lastLoginCleanup > 300_000) {
            lastLoginCleanup = now;
            loginBuckets.entrySet().removeIf(e -> now - e.getValue().windowStart > 120_000);
        }
        String fullKey = prefix + ":" + key;
        RateBucket bucket = loginBuckets.computeIfAbsent(fullKey, k -> new RateBucket(now));
        synchronized (bucket) {
            if (now - bucket.windowStart > 60_000) { bucket.windowStart = now; bucket.count = 0; }
            bucket.count++;
            if (bucket.count > max) {
                throw new io.javalin.http.TooManyRequestsResponse("rate limit exceeded");
            }
        }
    }

    private static String generateSessionToken() {
        byte[] bytes = new byte[48];
        RANDOM.nextBytes(bytes);
        return UUID.randomUUID().toString().replace("-", "") + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String generateHmacSecret() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String maskEmail(String email) {
        if (email == null || !email.contains("@")) return email;
        String[] parts = email.split("@");
        String local = parts[0]; String domain = parts[1];
        if (local.length() <= 2) return local.charAt(0) + "***@" + domain;
        return local.charAt(0) + "***" + local.charAt(local.length() - 1) + "@" + domain;
    }

    private static void send2faToTelegram(Long telegramId, String code) {
        if (telegramId == null) return;
        if (com.pwp.core.bots.BotOutbox.send(telegramId, "2fa",
                "🔐 <b>Код для входа в лаунчер</b>\n\nКод: <code>" + code + "</code>\n\n"
                + "Действует 5 минут. Никому его не сообщайте — даже администрации.")) {
            log.info("2FA sent to tg {}", telegramId);
        }
    }

    private static class RateBucket { long windowStart; int count; RateBucket(long n) { windowStart = n; } }

    // ── Перебор пароля по аккаунту (правило — pwp-logic LoginLockout; состояние — в памяти core) ──
    private static final ConcurrentHashMap<String, com.pwp.api.security.LoginLockout.State> lockouts = new ConcurrentHashMap<>();

    /** Ключ счёта: аккаунт, а для несуществующего логина — сам логин (ответ одинаковый, перебор ников не помогает). */
    private static String lockKey(Player pl, String login) {
        if (pl != null) return "acct:" + pl.uuid;
        return "login:" + (login == null ? "" : login.trim().toLowerCase(java.util.Locale.ROOT));
    }

    /** Пауза ещё идёт — ответ «попробуйте через N с» уже отправлен (пароль при этом не проверяется). */
    private static boolean lockedOut(io.javalin.http.Context ctx, String key) {
        long wait = com.pwp.api.security.LoginLockout.waitMs(lockouts.get(key), System.currentTimeMillis());
        if (wait <= 0) return false;
        ctx.json(ApiResponse.error("too many failed attempts, try again in "
                + com.pwp.api.security.LoginLockout.waitSeconds(wait) + " s"));
        return true;
    }

    private static void failed(String key, Player pl) {
        long now = System.currentTimeMillis();
        if (lockouts.size() > 10_000) {
            lockouts.entrySet().removeIf(e -> e.getValue().fresh(now).fails() == 0);
        }
        com.pwp.api.security.LoginLockout.State s =
                lockouts.compute(key, (k, old) -> com.pwp.api.security.LoginLockout.fail(old, now));
        if (s.fails() == com.pwp.api.security.LoginLockout.FREE_FAILS) {
            log.warn("Перебор пароля: {} неудач подряд по {}", s.fails(), key);
            if (pl != null) {
                try {
                    PlayerRepository.log(pl.uuid, "login_locked", "", s.fails() + " failed attempts in a row");
                } catch (java.sql.SQLException e) {
                    log.warn("login_locked: запись в журнал не удалась", e);
                }
            }
        }
    }

    private static void succeeded(String key) {
        lockouts.remove(key);
    }

    public static class RegisterReq { public String login, email, password; public long telegramId; public boolean acceptPrivacy; }
    public static class TgSetPasswordReq { public long telegramId; public String newPassword; public boolean revokeSessions; }
    public static class LoginReq { public String login, password; }
    public static class ReqUuid { public String uuid; }
    public static class Verify2faReq { public String uuid; public String code; }
    public static class ConfirmLoginReq { public long telegramId; public String ip; }
    public static class ChangePasswordReq { public String uuid; public String oldPassword, newPassword; }
    public static class SetPasswordReq { public String uuid; public String newPassword; }
    public static class Toggle2faReq { public String uuid; public boolean enabled; }
    public static class Send2faReq { public String uuid; }
    public static class LinkTelegramReq { public String login, password; public long telegramId; }
    public static class VerifyTokenReq { public String token; }
    public static class LogoutReq { public String token; }
    public static class UnlinkTelegramReq { public String uuid; public long telegramId; }
    public static class RefreshReq { public String refreshToken; }
    public static class HeartbeatReq { public String accessToken; public String hwid; }
    public static class RevokeReq { public String accessToken; }

    /** Ответ «аккаунт забанен» с причиной и сроком (null — навсегда) для экрана бана лаунчера. */
    static ApiResponse banned(Player pl) {
        ApiResponse r = ApiResponse.error("account is banned");
        java.util.Map<String, Object> ban = new java.util.HashMap<>();
        ban.put("banned", true);
        ban.put("reason", pl.banReason == null ? "" : pl.banReason);
        ban.put("until", pl.bannedUntil);
        r.data = ban;
        return r;
    }

}
