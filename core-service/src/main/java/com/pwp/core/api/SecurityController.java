package com.pwp.core.api;

import com.pwp.core.CoreApplication;
import com.pwp.core.bots.BotOutbox;
import com.pwp.core.db.DatabaseManager;
import com.pwp.core.db.PlayerRepository;
import com.pwp.core.model.ApiResponse;
import com.pwp.core.model.Player;
import io.javalin.Javalin;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

public class SecurityController {

    private static final Logger log = LoggerFactory.getLogger(SecurityController.class);

    /** Заявка подтверждения IP принадлежит владельцу сессии (uuid без учёта регистра и дефисов). */
    static boolean ownConfirmation(String sessionUuid, String owner) {
        if (sessionUuid == null || owner == null) return false;
        return sessionUuid.replace("-", "").equalsIgnoreCase(owner.replace("-", ""));
    }

    public SecurityController(Javalin app, CoreApplication.Config config) {

        app.post("/api/v1/auth/verify-ip", ctx -> {
            var body = ctx.bodyAsClass(VerifyIpReq.class);
            String uuid = body.uuid;
            String clientIp = body.ip != null ? body.ip : com.pwp.core.auth.ClientIp.of(ctx);

            Player pl = PlayerRepository.findByUuid(uuid);
            if (pl == null) {
                ctx.json(ApiResponse.error("Player not found"));
                return;
            }

            // IP matches last known → allow
            if (pl.lastIp != null && pl.lastIp.equals(clientIp)) {
                ctx.json(new VerifyIpResp(true, null, null));
                return;
            }

            // Check ip_blocks
            if (isIpBlocked(clientIp)) {
                ctx.json(new VerifyIpResp(false, "IP blocked for 1 hour", null));
                return;
            }

            // подтвердить новый IP можно только кнопкой в Telegram: без привязки — понятный отказ, а не вечное ожидание
            if (pl.telegramId == null) {
                ctx.json(new VerifyIpResp(false, "no telegram linked", null));
                return;
            }

            // Create pending confirmation
            long confirmId = createConfirmation(uuid, clientIp);

            // Send Telegram inline keyboard
            sendIpConfirmTelegram(pl.telegramId, pl.nickname, clientIp, confirmId);

            ctx.json(new VerifyIpResp(false, "IP confirmation required", confirmId));
        });

        app.get("/api/v1/auth/check-ip-confirm", ctx -> {
            long id = Params.longOr(ctx.queryParam("id"), -1);
            if (id <= 0) {
                ctx.status(400).json(ApiResponse.error("id required"));
                return;
            }
            // сессия лаунчера видит только свою заявку; ключ API (бот) — любую
            boolean session = "session".equals(ctx.attribute(com.pwp.core.auth.AuthMiddleware.AUTH_KIND));
            String sessionUuid = ctx.attribute(com.pwp.core.auth.AuthMiddleware.SESSION_UUID);
            try (Connection c = DatabaseManager.getConnection();
                 PreparedStatement ps = c.prepareStatement(
                     "SELECT status, player_uuid FROM ip_confirmations WHERE id = ?")) {
                ps.setLong(1, id);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next() && (!session || ownConfirmation(sessionUuid, rs.getString("player_uuid")))) {
                        String status = rs.getString("status");
                        if ("allow".equals(status)) {
                            ctx.json(new VerifyIpResp(true, null, null));
                        } else if ("deny".equals(status)) {
                            ctx.json(new VerifyIpResp(false, "IP denied", null));
                        } else {
                            ctx.json(new VerifyIpResp(false, "pending", id));
                        }
                    } else {
                        ctx.json(ApiResponse.error("Confirmation not found"));
                    }
                }
            } catch (Exception e) {
                log.error("check-ip-confirm error", e);
                ctx.status(500).json(ApiResponse.internal("SecurityController", e));
            }
        });

        app.post("/api/v1/auth/confirm-ip", ctx -> {
            var body = ctx.bodyAsClass(ConfirmIpReq.class);
            if (!"allow".equals(body.action) && !"deny".equals(body.action)) {
                ctx.json(ApiResponse.error("bad action")); return;
            }
            // кнопку «Это я / Не я» жмёт хозяин аккаунта: бот присылает Telegram нажавшего
            if (body.telegramId > 0) {
                String owner = uuidByConfirmId(body.confirmId);
                Player pl = owner == null ? null : PlayerRepository.findByUuid(owner);
                if (pl == null || pl.telegramId == null || pl.telegramId != body.telegramId) {
                    ctx.json(ApiResponse.error("not your confirmation")); return;
                }
            }
            try (Connection c = DatabaseManager.getConnection();
                 PreparedStatement ps = c.prepareStatement(
                     "UPDATE ip_confirmations SET status = ?, responded_at = NOW() WHERE id = ? AND status = 'pending'")) {
                ps.setString(1, body.action);
                ps.setLong(2, body.confirmId);
                int updated = ps.executeUpdate();

                // Get player_uuid and new_ip for later use
                String confirmedUuid = null;
                String newIp = null;
                try (PreparedStatement psGet = c.prepareStatement(
                    "SELECT player_uuid, new_ip FROM ip_confirmations WHERE id = ?")) {
                    psGet.setLong(1, body.confirmId);
                    try (ResultSet rs = psGet.executeQuery()) {
                        if (rs.next()) {
                            confirmedUuid = rs.getString("player_uuid");
                            newIp = rs.getString("new_ip");
                        }
                    }
                }

                if (updated > 0) {
                    if ("allow".equals(body.action) && confirmedUuid != null && newIp != null) {
                        // Update player's lastIp so next login matches
                        try (PreparedStatement psUpdate = c.prepareStatement(
                            "UPDATE players SET last_ip = ? WHERE uuid = ?")) {
                            psUpdate.setString(1, newIp);
                            psUpdate.setString(2, confirmedUuid);
                            psUpdate.executeUpdate();
                            // без адреса: связка «uuid — IP» уже в БД, в логе (хранится неделю) она лишняя
                            log.info("IP confirmed for {}: last_ip обновлён", confirmedUuid);
                        }
                    } else if ("deny".equals(body.action) && newIp != null) {
                        blockIp(newIp);
                    }
                }

                ctx.json(ApiResponse.ok("OK"));
            } catch (Exception e) {
                log.error("confirm-ip error", e);
                ctx.status(500).json(ApiResponse.internal("SecurityController", e));
            }
        });
    }

    private static boolean isIpBlocked(String ip) {
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement(
                 "SELECT COUNT(*) FROM ip_blocks WHERE ip = ? AND blocked_until > NOW()")) {
            ps.setString(1, ip);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getInt(1) > 0;
            }
        } catch (Exception e) {
            log.error("isIpBlocked error", e);
            return false;
        }
    }

    private static long createConfirmation(String uuid, String ip) {
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement(
                 "INSERT INTO ip_confirmations (player_uuid, new_ip) VALUES (?, ?)",
                 PreparedStatement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, uuid);
            ps.setString(2, ip);
            ps.executeUpdate();
            try (ResultSet rs = ps.getGeneratedKeys()) {
                if (rs.next()) return rs.getLong(1);
            }
        } catch (Exception e) {
            log.error("createConfirmation error", e);
        }
        return -1;
    }

    private static void blockIp(String ip) {
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement(
                 "INSERT INTO ip_blocks (ip, blocked_until) VALUES (?, DATE_ADD(NOW(), INTERVAL 1 HOUR))")) {
            ps.setString(1, ip);
            ps.executeUpdate();
        } catch (Exception e) {
            log.error("blockIp error", e);
        }
    }

    private static String uuidByConfirmId(long confirmId) {
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement(
                 "SELECT player_uuid FROM ip_confirmations WHERE id = ?")) {
            ps.setLong(1, confirmId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return rs.getString("player_uuid");
            }
        } catch (Exception e) {
            log.error("uuidByConfirmId error", e);
        }
        return null;
    }

    private static void sendIpConfirmTelegram(Long telegramId, String nickname, String ip, long confirmId) {
        if (telegramId == null || confirmId <= 0) return;
        String text = "⚠️ <b>Вход с нового IP</b>\n\n"
                + "В аккаунт <b>" + BotOutbox.escapeHtml(nickname) + "</b> входят с нового адреса:\n"
                + "📍 <code>" + BotOutbox.escapeHtml(ip) + "</code>\n\n"
                + "Это вы? Если нет — запретите вход и смените пароль в боте.";
        if (BotOutbox.sendKeyboard(telegramId, "ipconfirm", text, java.util.List.of(java.util.List.of(
                BotOutbox.button("✅ Это я", "ip_confirm_" + confirmId + "_allow"),
                BotOutbox.button("❌ Не я — запретить на час", "ip_confirm_" + confirmId + "_deny"))))) {
            log.info("IP confirm sent to tg {} (confirmId={})", telegramId, confirmId);
        }
    }

    public static class VerifyIpReq { public String uuid; public String ip; }
    public static class ConfirmIpReq { public long confirmId; public String action; public long telegramId; }
    public static class VerifyIpResp {
        public boolean success; public String error; public Long confirmId;
        public VerifyIpResp(boolean success, String error, Long confirmId) {
            this.success = success; this.error = error; this.confirmId = confirmId;
        }
    }
}
