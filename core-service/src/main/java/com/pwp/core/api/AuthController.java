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
    /** Все лимиты запросов (вход, проверки, 2FA, «забыл пароль» — по префиксу ключа), с чисткой старых окон. */
    private static final ConcurrentHashMap<String, RateBucket> loginBuckets = new ConcurrentHashMap<>();

    /** Игрок по логину. Шов для тестов. */
    interface Lookup {
        Player find(String login) throws Exception;
    }

    /** Швы для тестов без базы: игрок по uuid и запись 2FA (с журналом). */
    interface ByUuid {
        Player find(String uuid) throws Exception;
    }

    interface TwoFaWrite {
        void set(String uuid, boolean on, String ip) throws Exception;
    }

    static volatile ByUuid byUuid = PlayerRepository::findByUuid;
    static volatile TwoFaWrite twofaWrite = (uuid, on, ip) -> {
        PlayerRepository.toggle2fa(uuid, on);
        PlayerRepository.log(uuid, "toggle_2fa", ip, "2fa: " + on);
    };

    static volatile Lookup byLogin = PlayerRepository::findByLogin;

    public AuthController(Javalin app, CoreApplication.Config config) {

        // ── Check availability (rate-limited) ─────────────
        app.get("/api/v1/auth/check-login", ctx -> {
            checkRateLimit(com.pwp.core.auth.ClientIp.group(ctx), "check", 30, config);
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
            checkRateLimit(com.pwp.core.auth.ClientIp.group(ctx), "check", 30, config);
            String email = ctx.queryParam("email");
            boolean taken = email != null && PlayerRepository.findByEmail(email) != null;
            ctx.json(ApiResponse.ok(Map.of("available", !taken)));
        });

        // ── Register ──────────────────────────────────────
        app.post("/api/v1/auth/register", ctx -> {
            // Только бот регистрации (API-ключ, AccessPolicy.SERVER_ONLY). Логин = ник в игре (AccountRules);
            // e-mail необязателен (у старых аккаунтов остаётся); acceptPrivacy — согласие в том же запросе.
            RegisterReq req = ctx.bodyAsClass(RegisterReq.class);
            String email = req.email == null || req.email.isBlank() ? null : req.email.trim();
            if (email != null && !EMAIL_PATTERN.matcher(email).matches()) {
                ctx.json(ApiResponse.error("invalid email format")); return;
            }
            if (req.telegramId <= 0) {
                ctx.json(ApiResponse.error("telegram_id is required")); return;
            }
            if (email != null && PlayerRepository.findByEmail(email) != null) {
                ctx.json(ApiResponse.error("email already registered")); return;
            }
            // тот же код, что у открытой регистрации сайта и лаунчера (Accounts); у бота — с Telegram, без лимитов IP
            com.pwp.core.auth.Accounts.Created r = com.pwp.core.auth.Accounts.register(req.login, req.password, email,
                    req.acceptPrivacy, req.telegramId, com.pwp.core.auth.Accounts.VIA_BOT,
                    com.pwp.core.auth.ClientIp.of(ctx), "");
            if (r.error() != null) {
                ctx.json(ApiResponse.error(r.error())); return;
            }
            ctx.json(ApiResponse.ok(Map.of("uuid", r.player().uuid, "login", req.login)));
        });

        // ── Новый пароль из Telegram-бота (только API-ключ бота) ──
        // Хозяин аккаунта — тот, к чьему Telegram он привязан (на этом держится вся регистрация), поэтому старый
        // пароль и одобрение админа не нужны. revokeSessions — «в аккаунт зашёл не я»: выйти из всех лаунчеров.
        app.post("/api/v1/auth/tg/set-password", ctx -> {
            TgSetPasswordReq req = ctx.bodyAsClass(TgSetPasswordReq.class);
            if (req.telegramId <= 0) {
                ctx.json(ApiResponse.error("telegram_id is required")); return;
            }
            // на Telegram владельца бывает и альт (TelegramShare): бот присылает uuid выбранного в карточке аккаунта
            Player pl = PlayerRepository.findByTelegramId(req.telegramId, req.uuid);
            if (pl == null) {
                ctx.json(ApiResponse.error("player not found")); return;
            }
            String passErr = com.pwp.core.auth.AccountRules.passwordError(req.newPassword, pl.nickname);
            if (passErr != null) {
                ctx.json(ApiResponse.error(passErr)); return;
            }
            PlayerRepository.updatePassword(pl.uuid, BCrypt.hashpw(req.newPassword, BCrypt.gensalt(12)));
            if (req.revokeSessions) com.pwp.core.auth.Accounts.closeAllSessions(pl); // лаунчер, сайт, игра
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
            checkRateLimit(com.pwp.core.auth.ClientIp.group(ctx), "login", 10, config);
            LoginReq req = ctx.bodyAsClass(LoginReq.class);
            if (req.login == null || req.password == null) {
                ctx.json(ApiResponse.error("login and password required")); return;
            }
            // ник не по правилам — такого аккаунта нет: ответ тот же, ключей в памяти не заводим
            if (!com.pwp.core.auth.LoginGuard.loginShapeOk(req.login) || req.password.length() > 256) {
                ctx.json(ApiResponse.error("invalid login or password")); return;
            }
            Player pl = byLogin.find(req.login.trim());
            // перебор: пара «аккаунт + адрес» и аккаунт целиком (LoginGuard); попытка засчитана до проверки
            var attempt = com.pwp.core.auth.LoginGuard.begin(ctx, pl, req.login);
            if (attempt == null) return;
            if (pl == null || pl.passwordHash == null || !BCrypt.checkpw(req.password, pl.passwordHash)) {
                com.pwp.core.auth.LoginGuard.failed(attempt);
                ctx.json(ApiResponse.error("invalid login or password")); return;
            }
            com.pwp.core.auth.LoginGuard.succeeded(attempt);
            // Бан — после пароля: причину и срок видит только владелец аккаунта
            if (pl.isBanned) {
                ctx.json(banned(pl)); return;
            }
            if (!pl.privacyPolicyAccepted) {
                ctx.json(ApiResponse.error("privacy policy not accepted")); return;
            }

            String clientIp = com.pwp.core.auth.ClientIp.of(ctx);
            // 2FA шлёт код в Telegram: без привязки (аккаунт сайта) код слать некуда — 2FA такому аккаунту не включить
            boolean needs2fa = pl.launcher2faEnabled && pl.telegramId != null
                    && !PlayerRepository.isIpTrusted(pl.uuid, clientIp);

            if (needs2fa) {
                String code = com.pwp.core.auth.LoginGuard.issue2fa(pl.uuid, clientIp);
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
            checkRateLimit(com.pwp.core.auth.ClientIp.group(ctx), "2fa", 10, config);
            Verify2faReq req = ctx.bodyAsClass(Verify2faReq.class);
            if (req.uuid == null || req.code == null) {
                ctx.json(ApiResponse.error("uuid and code required")); return;
            }
            // код из 6 цифр: один счёт на аккаунт с сайтом (LoginGuard), код гаснет после 5 неверных вводов
            String uuid2fa = com.pwp.core.auth.LoginGuard.uuid(req.uuid);
            if (uuid2fa == null || !com.pwp.core.auth.LoginGuard.check2fa(uuid2fa, req.code.trim())) {
                ctx.json(ApiResponse.error("invalid or expired code")); return;
            }
            Player pl = PlayerRepository.findByUuid(uuid2fa);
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
            Player pl = PlayerRepository.findByTelegramId(req.telegramId, req.uuid);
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
            // ?uuid= — аккаунт, выбранный в боте, если на Telegram их несколько (TelegramShare); иначе главный
            List<Player> all = PlayerRepository.findAllByTelegramId(tgId);
            Player pl = PlayerRepository.findByTelegramId(tgId, ctx.queryParam("uuid"));
            if (pl == null) {
                ctx.json(ApiResponse.error("player not found")); return;
            }
            Map<String, Object> m = new HashMap<>();
            if (all.size() > 1) {
                List<Map<String, Object>> accs = new ArrayList<>();
                for (Player a : all) accs.add(Map.of("uuid", a.uuid, "nickname", a.nickname));
                m.put("accounts", accs);
            }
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
            var attempt = com.pwp.core.auth.LoginGuard.begin(ctx, pl, null);
            if (attempt == null) return;
            if (pl.passwordHash == null || req.oldPassword == null || !BCrypt.checkpw(req.oldPassword, pl.passwordHash)) {
                com.pwp.core.auth.LoginGuard.failed(attempt);
                ctx.json(ApiResponse.error("old password is incorrect")); return;
            }
            com.pwp.core.auth.LoginGuard.succeeded(attempt);
            String newHash = BCrypt.hashpw(req.newPassword, BCrypt.gensalt(12));
            PlayerRepository.updatePassword(req.uuid, newHash);
            // остальные входы аккаунта закрываются: тот, кто знал старый пароль, выходит; текущая сессия остаётся
            int closed = com.pwp.core.auth.Accounts.closeSessions(pl, com.pwp.core.auth.AuthMiddleware.sessionToken(ctx), 0);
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
                com.pwp.core.auth.Accounts.closeAllSessions(pl);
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
            Player pl = byUuid.find(req.uuid);
            if (pl == null) {
                ctx.json(ApiResponse.error("player not found")); return;
            }
            if (req.enabled && pl.telegramId == null) {
                ctx.json(ApiResponse.error("2fa requires telegram")); return; // код входа приходит в Telegram
            }
            // сессия игрока (лаунчер) — только с текущим паролем, как в кабинете: украденная сессия не снимает 2FA.
            // Бот (ключ API) — нет: он уже говорит с владельцем Telegram, а Telegram и есть второй фактор
            if ("session".equals(ctx.attribute(com.pwp.core.auth.AuthMiddleware.AUTH_KIND))) {
                if (req.password == null || req.password.isEmpty() || req.password.length() > 256) {
                    ctx.json(ApiResponse.error("password required")); return;
                }
                var attempt = com.pwp.core.auth.LoginGuard.begin(ctx, pl, null);
                if (attempt == null) return;
                if (pl.passwordHash == null || !BCrypt.checkpw(req.password, pl.passwordHash)) {
                    com.pwp.core.auth.LoginGuard.failed(attempt);
                    ctx.json(ApiResponse.error("invalid password")); return;
                }
                com.pwp.core.auth.LoginGuard.succeeded(attempt);
            }
            twofaWrite.set(req.uuid, req.enabled, com.pwp.core.auth.ClientIp.of(ctx));
            ctx.json(ApiResponse.ok("2fa " + (req.enabled ? "enabled" : "disabled")));
        });

        // ── Link telegram to existing account ────────────
        app.post("/api/v1/auth/link-telegram", ctx -> {
            LinkTelegramReq req = ctx.bodyAsClass(LinkTelegramReq.class);
            if (req.login == null || req.password == null || req.telegramId == 0) {
                ctx.json(ApiResponse.error("login, password and telegram_id required")); return;
            }
            if (!com.pwp.core.auth.LoginGuard.loginShapeOk(req.login) || req.password.length() > 256) {
                ctx.json(ApiResponse.error("invalid login or password")); return;
            }
            // проверка пароля: лимит по логину и по Telegram (ключ бота лимит по IP не проходит — иначе перебор)
            checkRateLimit(req.login.trim().toLowerCase(java.util.Locale.ROOT), "link-tg-login", 5, config);
            checkRateLimit(String.valueOf(req.telegramId), "link-tg-id", 10, config);
            Player pl = PlayerRepository.findByLogin(req.login.trim());
            var attempt = com.pwp.core.auth.LoginGuard.begin(ctx, pl, req.login);
            if (attempt == null) return;
            if (pl == null || pl.passwordHash == null || !BCrypt.checkpw(req.password, pl.passwordHash)) {
                com.pwp.core.auth.LoginGuard.failed(attempt);
                ctx.json(ApiResponse.error("invalid login or password")); return;
            }
            com.pwp.core.auth.LoginGuard.succeeded(attempt);
            // Check if telegram already linked to another account
            if (!PlayerRepository.canLinkTelegram(pl, req.telegramId)) {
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
            com.pwp.core.auth.TrustReward.grant(pl.uuid); // разовая награда за подтверждение (AccountTrust)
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
            // без Telegram код 2FA слать некуда — 2FA выключается вместе с привязкой
            String sql = "UPDATE players SET telegram_id = NULL, launcher_2fa_enabled = FALSE WHERE uuid = ?";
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
                Player owner = uuid == null ? null : PlayerRepository.findByUuid(uuid);
                if (owner != null) {
                    // «выйти везде»: лаунчеры, сайт и игровые токены (запущенная игра больше не войдёт на сервер)
                    com.pwp.core.auth.Accounts.closeAllSessions(owner);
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
            String code = com.pwp.core.auth.LoginGuard.issue2fa(pl.uuid, com.pwp.core.auth.ClientIp.of(ctx));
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

    static void send2faToTelegram(Long telegramId, String code) {
        if (telegramId == null) return;
        if (com.pwp.core.bots.BotOutbox.send(telegramId, "2fa",
                "🔐 <b>Код для входа в лаунчер</b>\n\nКод: <code>" + code + "</code>\n\n"
                + "Действует 5 минут. Никому его не сообщайте — даже администрации.")) {
            log.info("2FA sent to tg {}", telegramId);
        }
    }

    private static class RateBucket { long windowStart; int count; RateBucket(long n) { windowStart = n; } }

    public static class RegisterReq { public String login, email, password; public long telegramId; public boolean acceptPrivacy; }
    public static class TgSetPasswordReq { public long telegramId; public String uuid; public String newPassword; public boolean revokeSessions; }
    public static class LoginReq { public String login, password; }
    public static class ReqUuid { public String uuid; }
    public static class Verify2faReq { public String uuid; public String code; }
    public static class ConfirmLoginReq { public long telegramId; public String uuid; public String ip; }
    public static class ChangePasswordReq { public String uuid; public String oldPassword, newPassword; }
    public static class SetPasswordReq { public String uuid; public String newPassword; }
    public static class Toggle2faReq { public String uuid; public boolean enabled; public String password; }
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
