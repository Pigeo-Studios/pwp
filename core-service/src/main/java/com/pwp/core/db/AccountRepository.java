package com.pwp.core.db;

import com.pwp.api.security.WebAccess;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Аккаунт вне лаунчера (docs/LAUNCH_PROGRAM.md, волна 2): веб-сессии сайта, одноразовые коды («лаунчер → сайт»,
 * привязка Telegram), журнал регистраций для лимитов по IP и устройству. Токены и коды в базе — только SHA-256;
 * код восстановления — bcrypt в {@code players.recovery_hash}. Время — мс ({@code System.currentTimeMillis}).
 */
public final class AccountRepository {
    private AccountRepository() {}

    private static final SecureRandom RANDOM = new SecureRandom();

    public static final String[] TABLES = {
        "CREATE TABLE IF NOT EXISTS web_sessions ("
                + "id BIGINT AUTO_INCREMENT PRIMARY KEY, "
                + "token_hash CHAR(64) NOT NULL UNIQUE, "
                + "player_uuid VARCHAR(36) NOT NULL, "
                + "ip VARCHAR(45) NOT NULL DEFAULT '', "
                + "agent VARCHAR(160) NOT NULL DEFAULT '', "
                + "created_at BIGINT NOT NULL, "
                + "last_seen BIGINT NOT NULL, "
                + "expires_at BIGINT NOT NULL, "
                + "INDEX idx_web_sessions_player (player_uuid), "
                + "FOREIGN KEY (player_uuid) REFERENCES players(uuid) ON DELETE CASCADE)",
        "CREATE TABLE IF NOT EXISTS account_codes ("
                + "code_hash CHAR(64) PRIMARY KEY, "
                + "kind VARCHAR(16) NOT NULL, "
                + "player_uuid VARCHAR(36) NOT NULL, "
                + "created_at BIGINT NOT NULL, "
                + "expires_at BIGINT NOT NULL, "
                + "INDEX idx_account_codes_player (player_uuid, kind), "
                + "FOREIGN KEY (player_uuid) REFERENCES players(uuid) ON DELETE CASCADE)",
        "CREATE TABLE IF NOT EXISTS account_registrations ("
                + "id BIGINT AUTO_INCREMENT PRIMARY KEY, "
                + "player_uuid VARCHAR(36) NOT NULL, "
                + "via VARCHAR(16) NOT NULL, "
                + "ip VARCHAR(45) NOT NULL DEFAULT '', "
                + "hwid VARCHAR(64) NOT NULL DEFAULT '', "
                + "created_at BIGINT NOT NULL, "
                + "INDEX idx_account_reg_ip (ip, created_at), "
                + "INDEX idx_account_reg_hwid (hwid), "
                + "FOREIGN KEY (player_uuid) REFERENCES players(uuid) ON DELETE CASCADE)",
        // исключения «один компьютер на двоих» (MultiAccounts): пара аккаунт–устройство, кто и почему выдал
        "CREATE TABLE IF NOT EXISTS multiaccount_exemptions ("
                + "player_uuid VARCHAR(36) NOT NULL, "
                + "hwid VARCHAR(64) NOT NULL, "
                + "reason VARCHAR(200) NOT NULL DEFAULT '', "
                + "granted_by VARCHAR(64) NOT NULL DEFAULT '', "
                + "created_at BIGINT NOT NULL, "
                + "PRIMARY KEY (player_uuid, hwid), "
                + "FOREIGN KEY (player_uuid) REFERENCES players(uuid) ON DELETE CASCADE)"
    };

    /** Код «лаунчер → сайт». */
    public static final String CODE_WEB = "web";
    /** Код привязки Telegram по ссылке на бота. */
    public static final String CODE_TG = "tg";

    // ---------------------------------------------------------------- токены

    /** Случайный токен: {@code bytes} байт в hex. */
    public static String randomHex(int bytes) {
        byte[] b = new byte[bytes];
        RANDOM.nextBytes(b);
        return HexFormat.of().formatHex(b);
    }

    public static String sha256(String s) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Новый код восстановления ({@link WebAccess#formatRecovery}). */
    public static String newRecoveryCode() {
        int[] idx = new int[WebAccess.RECOVERY_LEN];
        for (int i = 0; i < idx.length; i++) idx[i] = RANDOM.nextInt(WebAccess.RECOVERY_ALPHABET.length());
        return WebAccess.formatRecovery(idx);
    }

    // ---------------------------------------------------------------- веб-сессии

    public record WebSession(long id, String uuid, String ip, String agent, long createdAt, long lastSeen) {}

    /** Новая веб-сессия; возвращает токен (в базе — только хэш). */
    public static String createWebSession(String uuid, String ip, String agent, long now) throws SQLException {
        String token = randomHex(32);
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "INSERT INTO web_sessions (token_hash, player_uuid, ip, agent, created_at, last_seen, expires_at) "
                             + "VALUES (?, ?, ?, ?, ?, ?, ?)")) {
            ps.setString(1, sha256(token));
            ps.setString(2, uuid);
            ps.setString(3, clip(ip, 45));
            ps.setString(4, clip(agent, 160));
            ps.setLong(5, now);
            ps.setLong(6, now);
            ps.setLong(7, WebAccess.expiresAt(now));
            ps.executeUpdate();
        }
        return token;
    }

    /** Сессия по токену (живая, игрок не забанен — это проверяет вызывающий); срок скользит. null — нет. */
    public static WebSession findWebSession(String token, long now) throws SQLException {
        if (token == null || token.length() != 64) return null;
        String hash = sha256(token);
        WebSession s;
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT id, player_uuid, ip, agent, created_at, last_seen FROM web_sessions "
                             + "WHERE token_hash = ? AND expires_at > ?")) {
            ps.setString(1, hash);
            ps.setLong(2, now);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return null;
                s = new WebSession(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getLong(5),
                        rs.getLong(6));
            }
        }
        if (WebAccess.shouldTouch(s.lastSeen(), now)) {
            try (Connection c = DatabaseManager.getConnection();
                 PreparedStatement ps = c.prepareStatement(
                         "UPDATE web_sessions SET last_seen = ?, expires_at = ? WHERE id = ?")) {
                ps.setLong(1, now);
                ps.setLong(2, WebAccess.expiresAt(now));
                ps.setLong(3, s.id());
                ps.executeUpdate();
            }
        }
        return s;
    }

    public static List<WebSession> webSessions(String uuid, long now) throws SQLException {
        List<WebSession> out = new ArrayList<>();
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT id, player_uuid, ip, agent, created_at, last_seen FROM web_sessions "
                             + "WHERE player_uuid = ? AND expires_at > ? ORDER BY last_seen DESC LIMIT 50")) {
            ps.setString(1, uuid);
            ps.setLong(2, now);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(new WebSession(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4),
                            rs.getLong(5), rs.getLong(6)));
                }
            }
        }
        return out;
    }

    /** Закрыть одну свою веб-сессию; true — была. */
    public static boolean deleteWebSession(String uuid, long id) throws SQLException {
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement("DELETE FROM web_sessions WHERE id = ? AND player_uuid = ?")) {
            ps.setLong(1, id);
            ps.setString(2, uuid);
            return ps.executeUpdate() > 0;
        }
    }

    public static void deleteWebSessionByToken(String token) throws SQLException {
        if (token == null) return;
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement("DELETE FROM web_sessions WHERE token_hash = ?")) {
            ps.setString(1, sha256(token));
            ps.executeUpdate();
        }
    }

    /** Закрыть все веб-сессии игрока, кроме {@code keepId} (0 — все). */
    public static int deleteWebSessions(String uuid, long keepId) throws SQLException {
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement("DELETE FROM web_sessions WHERE player_uuid = ? AND id <> ?")) {
            ps.setString(1, uuid);
            ps.setLong(2, keepId);
            return ps.executeUpdate();
        }
    }

    // ---------------------------------------------------------------- одноразовые коды

    /** Новый код вида {@code kind}; прежние коды этого вида у игрока гаснут. Код — 32 hex-знака (128 бит). */
    public static String issueCode(String kind, String uuid, long ttlMs, long now) throws SQLException {
        String code = randomHex(16);
        try (Connection c = DatabaseManager.getConnection()) {
            try (PreparedStatement ps = c.prepareStatement(
                    "DELETE FROM account_codes WHERE (player_uuid = ? AND kind = ?) OR expires_at < ?")) {
                ps.setString(1, uuid);
                ps.setString(2, kind);
                ps.setLong(3, now);
                ps.executeUpdate();
            }
            try (PreparedStatement ps = c.prepareStatement(
                    "INSERT INTO account_codes (code_hash, kind, player_uuid, created_at, expires_at) VALUES (?, ?, ?, ?, ?)")) {
                ps.setString(1, sha256(code));
                ps.setString(2, kind);
                ps.setString(3, uuid);
                ps.setLong(4, now);
                ps.setLong(5, now + ttlMs);
                ps.executeUpdate();
            }
        }
        return code;
    }

    /** Погасить код: uuid владельца или null (нет, чужой вид, истёк). Второй раз тот же код не сработает. */
    public static synchronized String redeemCode(String kind, String code, long now) throws SQLException {
        if (code == null || code.length() != 32) return null;
        String hash = sha256(code.trim().toLowerCase(java.util.Locale.ROOT));
        try (Connection c = DatabaseManager.getConnection()) {
            String uuid = null;
            long expires = 0;
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT player_uuid, expires_at FROM account_codes WHERE code_hash = ? AND kind = ?")) {
                ps.setString(1, hash);
                ps.setString(2, kind);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        uuid = rs.getString(1);
                        expires = rs.getLong(2);
                    }
                }
            }
            if (uuid == null) return null;
            try (PreparedStatement ps = c.prepareStatement("DELETE FROM account_codes WHERE code_hash = ?")) {
                ps.setString(1, hash);
                if (ps.executeUpdate() == 0) return null; // погасили параллельно
            }
            return expires > now ? uuid : null;
        }
    }

    // ---------------------------------------------------------------- регистрации и устройства

    public static void recordRegistration(String uuid, String via, String ip, String hwid, long now) throws SQLException {
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "INSERT INTO account_registrations (player_uuid, via, ip, hwid, created_at) VALUES (?, ?, ?, ?, ?)")) {
            ps.setString(1, uuid);
            ps.setString(2, via);
            ps.setString(3, clip(ip, 45));
            ps.setString(4, clip(hwid, 64));
            ps.setLong(5, now);
            ps.executeUpdate();
        }
    }

    /** Сколько аккаунтов заведено с IP после {@code since}. */
    public static int registrationsFromIp(String ip, long since) throws SQLException {
        if (ip == null || ip.isEmpty()) return 0;
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT COUNT(*) FROM account_registrations WHERE ip = ? AND created_at > ?")) {
            ps.setString(1, ip);
            ps.setLong(2, since);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

    /**
     * Аккаунты, известные на устройстве: входили с него (история HWID, сессии античита) или заведены на нём.
     */
    public static List<String> accountsOnDevice(String hwid) throws SQLException {
        List<String> out = new ArrayList<>();
        if (hwid == null || hwid.isEmpty()) return out;
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT account_uuid FROM hwid_history WHERE hwid = ? "
                             + "UNION SELECT player_uuid FROM anticheat_sessions WHERE hwid = ? "
                             + "UNION SELECT player_uuid FROM account_registrations WHERE hwid = ?")) {
            ps.setString(1, hwid);
            ps.setString(2, hwid);
            ps.setString(3, hwid);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) out.add(rs.getString(1));
            }
        }
        return out;
    }

    // ---------------------------------------------------------------- код восстановления

    public static void setRecoveryHash(String uuid, String hash) throws SQLException {
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement("UPDATE players SET recovery_hash = ? WHERE uuid = ?")) {
            ps.setString(1, hash);
            ps.setString(2, uuid);
            ps.executeUpdate();
        }
    }

    public static String recoveryHash(String uuid) throws SQLException {
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement("SELECT recovery_hash FROM players WHERE uuid = ?")) {
            ps.setString(1, uuid);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getString(1) : null;
            }
        }
    }

    /** Сессии лаунчера игрока (для «мои входы»): ip, когда вошёл, последний heartbeat. */
    public static List<Map<String, Object>> launcherSessions(String uuid) throws SQLException {
        List<Map<String, Object>> out = new ArrayList<>();
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT id, ip, created_at, last_heartbeat FROM sessions "
                             + "WHERE player_uuid = ? AND expires_at > CURRENT_TIMESTAMP ORDER BY id DESC LIMIT 20")) {
            ps.setString(1, uuid);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("id", rs.getLong(1));
                    m.put("ip", maskIp(rs.getString(2)));
                    java.sql.Timestamp created = rs.getTimestamp(3);
                    java.sql.Timestamp hb = rs.getTimestamp(4);
                    m.put("createdAt", created == null ? 0 : created.getTime());
                    m.put("lastSeen", hb == null ? (created == null ? 0 : created.getTime()) : hb.getTime());
                    out.add(m);
                }
            }
        }
        return out;
    }

    /** IP наполовину: игроку достаточно узнать «свой ли это дом», целиком адрес не показываем. */
    public static String maskIp(String ip) {
        if (ip == null || ip.isEmpty()) return "";
        int dot = ip.indexOf('.');
        if (dot > 0) {
            int second = ip.indexOf('.', dot + 1);
            return second > 0 ? ip.substring(0, second) + ".*.*" : ip;
        }
        int colon = ip.indexOf(':');
        return colon > 0 ? ip.substring(0, colon) + ":…" : ip;
    }

    private static String clip(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max);
    }
}
