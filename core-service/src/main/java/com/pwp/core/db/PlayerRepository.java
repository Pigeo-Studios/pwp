package com.pwp.core.db;

import com.pwp.core.model.*;

import java.sql.*;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.security.SecureRandom;

public class PlayerRepository {
   private static final org.slf4j.Logger PWP_LOG = org.slf4j.LoggerFactory.getLogger(PlayerRepository.class);

    public static Player findByUuid(String uuid) throws SQLException {
        String sql = "SELECT * FROM players WHERE uuid = ?";
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, uuid);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return mapPlayer(rs);
            }
        }
        return null;
    }

    public static Player findByAccountId(long accountId) throws SQLException {
        String sql = "SELECT * FROM players WHERE id = ?";
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setLong(1, accountId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return mapPlayer(rs);
            }
        }
        return null;
    }

    public static Player createOrUpdate(String uuid, String nickname) throws SQLException {
        String sql = "INSERT INTO players (uuid, nickname) VALUES (?, ?) " +
                "ON DUPLICATE KEY UPDATE nickname = VALUES(nickname), last_join = CURRENT_TIMESTAMP";
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, uuid);
            ps.setString(2, nickname);
            ps.executeUpdate();
        }
        ensureRowExists(uuid, "player_stats");
        ensureRowExists(uuid, "player_currency");
        ensureRowExists(uuid, "player_xp");
        Player p = findByUuid(uuid);
        if (p != null) {
            try (Connection c = DatabaseManager.getConnection();
                 PreparedStatement ps = c.prepareStatement("SELECT id FROM players WHERE uuid = ?")) {
                ps.setString(1, uuid);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) p.accountId = rs.getLong("id");
                }
            }
        }
        return p;
    }

    private static void ensureRowExists(String uuid, String table) throws SQLException {
        String sql = "INSERT IGNORE INTO " + table + " (uuid) VALUES (?)";
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, uuid);
            ps.executeUpdate();
        }
    }

    public static PlayerStats getStats(String uuid) throws SQLException {
        String sql = "SELECT * FROM player_stats WHERE uuid = ?";
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, uuid);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return mapStats(rs);
            }
        }
        return null;
    }

    public static void ensurePlayerExists(String uuid) throws SQLException {
        String sql = "INSERT IGNORE INTO players (uuid, nickname) VALUES (?, 'unknown')";
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, uuid);
            ps.executeUpdate();
        }
        ensureRowExists(uuid, "player_stats");
        ensureRowExists(uuid, "player_currency");
        ensureRowExists(uuid, "player_xp");
    }

    public static void updateStats(String uuid, PlayerStats delta) throws SQLException {
        ensurePlayerExists(uuid);
        String sql = "UPDATE player_stats SET "
                + "kills = kills + ?, deaths = deaths + ?, "
                + "assists = assists + ?, "
                + "wins = wins + ?, losses = losses + ?, "
                + "playtime_seconds = playtime_seconds + ?, "
                + "shots_fired = shots_fired + ?, shots_hit = shots_hit + ?, "
                + "revives = revives + ?, "
                + "vehicle_kills = vehicle_kills + ?, "
                + "captures = captures + ?, "
                + "damage_dealt = damage_dealt + ?, "
                + "healing_done = healing_done + ?, "
                + "supplies_delivered = supplies_delivered + ?, "
                + "longest_kill = GREATEST(longest_kill, ?), "
                + "best_kill_streak = GREATEST(best_kill_streak, ?), "
                + "matches_played = matches_played + ?, "
                + "vehicles_destroyed = vehicles_destroyed + ?, "
                + "air_vehicles_destroyed = air_vehicles_destroyed + ?, "
                + "team_kills = team_kills + ?, "
                + "current_win_streak = CASE WHEN ? > 0 THEN current_win_streak + 1 ELSE 0 END, "
                + "best_win_streak = GREATEST(best_win_streak, CASE WHEN ? > 0 THEN current_win_streak + 1 ELSE 0 END), "
                + "survival_time = survival_time + ?, "
                + "headshots = headshots + ?, "
                + MatchPlayerColumns.careerSetSql() + " "
                + "WHERE uuid = ?";
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            int i = 1;
            ps.setInt(i++, delta.kills);
            ps.setInt(i++, delta.deaths);
            ps.setInt(i++, delta.assists);
            ps.setInt(i++, delta.wins);
            ps.setInt(i++, delta.losses);
            ps.setLong(i++, delta.playtimeSeconds);
            ps.setInt(i++, delta.shotsFired);
            ps.setInt(i++, delta.shotsHit);
            ps.setInt(i++, delta.revives);
            ps.setInt(i++, delta.vehicleKills);
            ps.setInt(i++, delta.captures);
            ps.setDouble(i++, delta.damageDealt);
            ps.setDouble(i++, delta.healingDone);
            ps.setInt(i++, delta.suppliesDelivered);
            ps.setDouble(i++, delta.longestKill);
            ps.setInt(i++, delta.bestKillStreak);
            ps.setInt(i++, delta.matchesPlayed);
            ps.setInt(i++, delta.vehiclesDestroyed);
            ps.setInt(i++, delta.airVehiclesDestroyed);
            ps.setInt(i++, delta.teamKills);
            ps.setInt(i++, delta.wins);  // current_win_streak trigger
            ps.setInt(i++, delta.wins);  // best_win_streak trigger
            ps.setLong(i++, delta.survivalTime);
            ps.setInt(i++, delta.headshots);
            for (MatchPlayerColumns.Col<PlayerStats> col : MatchPlayerColumns.CAREER) ps.setLong(i++, col.of(delta));
            ps.setString(i, uuid);
            ps.executeUpdate();
        }
    }

    private static final Map<String, String> ORDER_BY_COLUMNS = Map.ofEntries(
        Map.entry("kills", "ps.kills"),
        Map.entry("assists", "ps.assists"),
        Map.entry("deaths", "ps.deaths"),
        Map.entry("wins", "ps.wins"),
        Map.entry("winrate", "(ps.wins / GREATEST(ps.wins + ps.losses, 1))"),
        Map.entry("playtime", "ps.playtime_seconds"),
        Map.entry("kd", "(ps.kills / GREATEST(ps.deaths, 1))"),
        Map.entry("vehicle_kills", "ps.vehicle_kills"),
        Map.entry("captures", "ps.captures"),
        Map.entry("damage", "ps.damage_dealt"),
        Map.entry("healing", "ps.healing_done"),
        Map.entry("vehicles_destroyed", "ps.vehicles_destroyed"),
        Map.entry("air_destroyed", "ps.air_vehicles_destroyed"),
        Map.entry("headshots", "ps.headshots"),
        Map.entry("score", "(ps.kills * 100 + ps.vehicle_kills * 150 + ps.captures * 200 + ps.revives * 75 + ps.healing_done)"),
        Map.entry("level", "px.level"),
        Map.entry("prestige", "px.prestige")
    );

    /** Надетые титул и нашивка (роль ALL) — LEFT JOIN, у кого нет — NULL. */
    static final String BADGE_JOINS =
            "LEFT JOIN player_equipment et ON et.uuid = p.uuid AND et.slot_type = 'TITLE' AND et.role = 'ALL' " +
            "LEFT JOIN player_cosmetics ct ON ct.item_uuid = et.item_uuid " +
            "LEFT JOIN skin_definitions st ON st.skin_id = ct.skin_id " +
            "LEFT JOIN player_equipment ep ON ep.uuid = p.uuid AND ep.slot_type = 'PATCH' AND ep.role = 'ALL' " +
            "LEFT JOIN player_cosmetics cp ON cp.item_uuid = ep.item_uuid " +
            "LEFT JOIN skin_definitions sp ON sp.skin_id = cp.skin_id ";

    private static String nz(String s) {
        return s == null ? "" : s;
    }

    /** Надетые титул и нашивка одного игрока — в профиль (лобби показывает их у ника). */
    public static void fillBadge(PlayerProfile pp, String uuid) throws SQLException {
        String sql = "SELECT ct.skin_id AS title_id, st.name AS title_name, cp.skin_id AS patch_id, "
                + "sp.model_path AS patch_model FROM players p " + BADGE_JOINS + "WHERE p.uuid = ?";
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, uuid);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    pp.title = nz(rs.getString("title_id"));
                    pp.titleName = nz(rs.getString("title_name"));
                    pp.patch = com.pwp.api.cosmetics.CosmeticRules.patchIcon(
                            nz(rs.getString("patch_id")), rs.getString("patch_model"));
                }
            }
        }
    }

    /**
     * Аватарка для сайта и лаунчера (волна 3): вне боя — надетая нашивка, иначе нейтральная ({@code Avatar.choose});
     * код {@code p:<значок>} или пусто. Картинка — {@code /patch/<значок>.png} сайта.
     */
    public static String avatar(String uuid) throws SQLException {
        String sql = "SELECT cp.skin_id AS patch_id, sp.model_path AS patch_model FROM players p " + BADGE_JOINS
                + "WHERE p.uuid = ?";
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, uuid);
            try (ResultSet rs = ps.executeQuery()) {
                String icon = rs.next()
                        ? com.pwp.api.cosmetics.CosmeticRules.patchIcon(nz(rs.getString("patch_id")), rs.getString("patch_model"))
                        : "";
                return com.pwp.api.social.Avatar.choose(icon, null, false, false).encode();
            }
        }
    }

    public static List<PlayerProfile> getLeaderboard(String orderBy, int limit, int offset) throws SQLException {
        String column = ORDER_BY_COLUMNS.getOrDefault(orderBy, "ps.kills");
        String sql = "SELECT p.uuid, p.nickname, ps.kills, ps.deaths, ps.assists, ps.wins, ps.losses, " +
                "ps.playtime_seconds, ps.vehicle_kills, ps.captures, ps.damage_dealt, ps.healing_done, " +
                "ps.vehicles_destroyed, ps.air_vehicles_destroyed, " +
                "ps.team_kills, ps.headshots, ps.supplies_delivered, ps.longest_kill, ps.best_kill_streak, " +
                "ps.matches_played, ps.current_win_streak, ps.best_win_streak, " +
                "ps.survival_time, ps.shots_fired, ps.shots_hit, ps.revives, " +
                MatchPlayerColumns.careerSelect("ps") + ", " +
                "px.level, px.prestige, px.xp, " +
                "ct.skin_id AS title_id, st.name AS title_name, cp.skin_id AS patch_id, sp.model_path AS patch_model " +
                "FROM players p " +
                "JOIN player_stats ps ON p.uuid = ps.uuid " +
                "JOIN player_currency pc ON p.uuid = pc.uuid " +
                "JOIN player_xp px ON p.uuid = px.uuid " +
                BADGE_JOINS +
                "WHERE " + RANKED + " " +
                "ORDER BY " + column + " DESC LIMIT ? OFFSET ?";
        List<PlayerProfile> list = new ArrayList<>();
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, limit);
            ps.setInt(2, offset);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    PlayerProfile pp = new PlayerProfile();
                    pp.player = new Player();
                    pp.player.uuid = rs.getString("uuid");
                    pp.player.nickname = rs.getString("nickname");
                    pp.stats = mapStats(rs);
                    // монеты чужих игроков в лидерах не отдаём (coins = 0): кошелёк — только в своём профиле
                    pp.level = rs.getInt("level");
                    pp.prestige = rs.getInt("prestige");
                    pp.xp = rs.getLong("xp");
                    // этап 8: титул и нашивка — их видят все в «Лидерах» лобби (не бой: ники и так открыты)
                    pp.title = nz(rs.getString("title_id"));
                    pp.titleName = nz(rs.getString("title_name"));
                    pp.patch = com.pwp.api.cosmetics.CosmeticRules.patchIcon(
                            nz(rs.getString("patch_id")), rs.getString("patch_model"));
                    list.add(pp);
                }
            }
        }
        return list;
    }

    // ── Account methods ──────────────────────────────

    /** Главный аккаунт на Telegram ({@link com.pwp.api.security.TelegramShare#pick}); на Telegram их бывает несколько. */
    public static Player findByTelegramId(long telegramId) throws SQLException {
        return findByTelegramId(telegramId, null);
    }

    /** {@code wantedUuid}, если он привязан к этому Telegram, иначе главный аккаунт; ничего — null. */
    public static Player findByTelegramId(long telegramId, String wantedUuid) throws SQLException {
        List<Player> all = findAllByTelegramId(telegramId);
        List<com.pwp.api.security.TelegramShare.Account> accs = new ArrayList<>();
        for (Player p : all) accs.add(new com.pwp.api.security.TelegramShare.Account(p.uuid, p.role));
        var chosen = com.pwp.api.security.TelegramShare.pick(accs, wantedUuid);
        if (chosen == null) return null;
        for (Player p : all) if (p.uuid.equals(chosen.uuid())) return p;
        return null;
    }

    /** Все аккаунты на Telegram — по дате регистрации (обычно один; альты — только у владельца/админов). */
    public static List<Player> findAllByTelegramId(long telegramId) throws SQLException {
        String sql = "SELECT * FROM players WHERE telegram_id = ? ORDER BY first_join, uuid";
        List<Player> list = new ArrayList<>();
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setLong(1, telegramId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) list.add(mapPlayer(rs));
            }
        }
        return list;
    }

    /**
     * Можно ли привязать Telegram к {@code pl}: свободен, уже его или на нём владелец/админ ({@link
     * com.pwp.api.security.TelegramShare#canLink}).
     */
    public static boolean canLinkTelegram(Player pl, long telegramId) throws SQLException {
        List<com.pwp.api.security.TelegramShare.Account> others = new ArrayList<>();
        for (Player p : findAllByTelegramId(telegramId)) {
            if (!p.uuid.equals(pl.uuid)) others.add(new com.pwp.api.security.TelegramShare.Account(p.uuid, p.role));
        }
        return com.pwp.api.security.TelegramShare.canLink(others, pl.role);
    }

    public static Player findByLogin(String login) throws SQLException {
        String sql = "SELECT * FROM players WHERE login = ?";
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, login);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return mapPlayer(rs);
            }
        }
        return null;
    }

    public static Player findByEmail(String email) throws SQLException {
        String sql = "SELECT * FROM players WHERE email = ?";
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, email);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return mapPlayer(rs);
            }
        }
        return null;
    }

    public static Player findByNickname(String nickname) throws SQLException {
        String sql = "SELECT * FROM players WHERE nickname = ?";
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, nickname);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return mapPlayer(rs);
            }
        }
        return null;
    }

    /** telegramId null — аккаунт без Telegram (открытая регистрация сайта и лаунчера). */
    public static Player register(String uuid, String nickname, String login, String email, String passwordHash, Long telegramId) throws SQLException {
        // Ник уже есть в любом виде (аккаунт, игрок без пароля, болванчик) — занят: null. Раньше регистрация
        // «усыновляла» строку без пароля, и чужой ник со статистикой доставался первому, кто его назвал.
        if (findByNickname(nickname) != null) return null;
        String sql = "INSERT INTO players (uuid, nickname, login, email, password_hash, telegram_id) VALUES (?, ?, ?, ?, ?, ?)";
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, uuid);
            ps.setString(2, nickname);
            ps.setString(3, login);
            ps.setString(4, email);
            ps.setString(5, passwordHash);
            if (telegramId == null) ps.setNull(6, java.sql.Types.BIGINT);
            else ps.setLong(6, telegramId);
            ps.executeUpdate();
        }
        ensureRowExists(uuid, "player_stats");
        ensureRowExists(uuid, "player_currency");
        ensureRowExists(uuid, "player_xp");
        return findByUuid(uuid);
    }

    /** Привязать Telegram к аккаунту (код из ссылки личного кабинета; проверки — у вызывающего). */
    /**
     * Аккаунт проверен — Telegram привязан 1 к 1 ({@code AccountTrust}): топы, клан, турниры, роль персонала, 2FA.
     */
    public static boolean isVerified(Connection c, String uuid) throws SQLException {
        if (uuid == null || uuid.isEmpty()) return false;
        try (PreparedStatement ps = c.prepareStatement("SELECT telegram_id FROM players WHERE uuid = ?")) {
            ps.setString(1, uuid);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getObject(1) != null;
            }
        }
    }

    public static boolean isVerified(String uuid) throws SQLException {
        try (Connection c = DatabaseManager.getConnection()) {
            return isVerified(c, uuid);
        }
    }

    public static void setTelegram(String uuid, long telegramId) throws SQLException {
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement("UPDATE players SET telegram_id = ? WHERE uuid = ?")) {
            ps.setLong(1, telegramId);
            ps.setString(2, uuid);
            ps.executeUpdate();
        }
    }

    public static void updatePassword(String uuid, String newHash) throws SQLException {
        String sql = "UPDATE players SET password_hash = ? WHERE uuid = ?";
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, newHash);
            ps.setString(2, uuid);
            ps.executeUpdate();
        }
    }

    public static void updateLastLogin(String uuid, String ip) throws SQLException {
        String sql = "UPDATE players SET last_join = CURRENT_TIMESTAMP, last_ip = ? WHERE uuid = ?";
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, ip);
            ps.setString(2, uuid);
            ps.executeUpdate();
        }
    }

    public static void acceptPrivacy(String uuid) throws SQLException {
        String sql = "UPDATE players SET privacy_policy_accepted = TRUE WHERE uuid = ?";
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, uuid);
            ps.executeUpdate();
        }
    }

    public static void toggle2fa(String uuid, boolean enabled) throws SQLException {
        String sql = "UPDATE players SET launcher_2fa_enabled = ? WHERE uuid = ?";
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setBoolean(1, enabled);
            ps.setString(2, uuid);
            ps.executeUpdate();
        }
    }

    public static void setBan(String uuid, boolean banned, String reason) throws SQLException {
        // Вечный бан/разбан: banned_until всегда сбрасываем, чтобы не оставался «просроченный» статус
        setBan(uuid, banned, reason, null);
    }

    /** Бан/разбан с указанием срока действия (banned_until = null для вечного). */
    public static void setBan(String uuid, boolean banned, String reason, java.sql.Timestamp bannedUntil) throws SQLException {
        String sql = "UPDATE players SET is_banned = ?, ban_reason = ?, banned_until = ? WHERE uuid = ?";
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setBoolean(1, banned);
            ps.setString(2, reason);
            ps.setTimestamp(3, bannedUntil);
            ps.setString(4, uuid);
            ps.executeUpdate();
        }
    }

    /** Истёк ли временный бан (banned_until в прошлом). */
    public static boolean isBanExpired(Player pl) {
        if (pl == null || pl.bannedUntil == null || pl.bannedUntil.isEmpty()) return false;
        try {
            java.sql.Timestamp until = java.sql.Timestamp.valueOf(pl.bannedUntil.replace('T', ' '));
            return until.before(new java.util.Date());
        } catch (Exception e) {
            return false;
        }
    }

    public static void setRole(String uuid, String role) throws SQLException {
        String sql = "UPDATE players SET role = ? WHERE uuid = ?";
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, role);
            ps.setString(2, uuid);
            ps.executeUpdate();
        }
    }

    // ── Trusted IPs ──────────────────────────────────

    public static boolean isIpTrusted(String playerUuid, String ip) throws SQLException {
        String sql = "SELECT 1 FROM trusted_ips WHERE player_uuid = ? AND ip = ?";
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, playerUuid);
            ps.setString(2, ip);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    public static void trustIp(String playerUuid, String ip) throws SQLException {
        String sql = "INSERT IGNORE INTO trusted_ips (player_uuid, ip) VALUES (?, ?)";
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, playerUuid);
            ps.setString(2, ip);
            ps.executeUpdate();
        }
    }

    // ── Sessions (v1) ────────────────────────────────

    public static void createSession(String playerUuid, String token, String ip) throws SQLException {
        String sql = "INSERT INTO sessions (player_uuid, token, ip, expires_at) VALUES (?, ?, ?, DATE_ADD(CURRENT_TIMESTAMP, INTERVAL 7 DAY))";
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, playerUuid);
            ps.setString(2, token);
            ps.setString(3, ip);
            ps.executeUpdate();
        }
    }

    public static String findSessionPlayer(String token) throws SQLException {
        String sql = "SELECT s.player_uuid, p.is_banned FROM sessions s JOIN players p ON s.player_uuid = p.uuid WHERE (s.access_token = ? OR s.token = ?) AND s.expires_at > CURRENT_TIMESTAMP";
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, com.pwp.core.auth.TokenHash.of(token));
            ps.setString(2, com.pwp.core.auth.TokenHash.of(token));
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next() && !rs.getBoolean("is_banned")) {
                    return rs.getString("player_uuid");
                }
            }
        }
        return null;
    }

    public static void deleteSession(String token) throws SQLException {
        String sql = "DELETE FROM sessions WHERE token = ?";
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, com.pwp.core.auth.TokenHash.of(token));
            ps.executeUpdate();
        }
    }

    // ── Sessions (v2: access/refresh tokens) ─────────
    private static final SecureRandom SESSION_RNG = new SecureRandom();

    public static String generateSessionKey() {
        byte[] key = new byte[32];
        SESSION_RNG.nextBytes(key);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(key);
    }

    public static String generateTokenPart() {
        byte[] bytes = new byte[48];
        SESSION_RNG.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    public static void createSessionV2(String playerUuid, String accessToken, String refreshToken, String sessionKey, String ip) throws SQLException {
        createSessionV2(playerUuid, accessToken, refreshToken, sessionKey, ip, null);
    }

    public static void createSessionV2(String playerUuid, String accessToken, String refreshToken, String sessionKey, String ip, String hmacSecret) throws SQLException {
        String sql = "INSERT INTO sessions (player_uuid, token, access_token, refresh_token, session_key, hmac_secret, ip, expires_at) "
                    + "VALUES (?, ?, ?, ?, ?, ?, ?, DATE_ADD(CURRENT_TIMESTAMP, INTERVAL 7 DAY))";
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, playerUuid);
            // в базе — только SHA-256 токенов (TokenHash): дамп не даёт живых входов
            ps.setString(2, com.pwp.core.auth.TokenHash.of(accessToken)); // token column for backward compat
            ps.setString(3, com.pwp.core.auth.TokenHash.of(accessToken));
            ps.setString(4, com.pwp.core.auth.TokenHash.of(refreshToken));
            ps.setString(5, sessionKey);
            ps.setString(6, hmacSecret);
            ps.setString(7, ip);
            ps.executeUpdate();
        }
    }

    public static String findHmacSecretByAccessToken(String accessToken) throws SQLException {
        String sql = "SELECT hmac_secret FROM sessions WHERE (access_token = ? OR token = ?) AND expires_at > CURRENT_TIMESTAMP AND hmac_secret IS NOT NULL";
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, com.pwp.core.auth.TokenHash.of(accessToken));
            ps.setString(2, com.pwp.core.auth.TokenHash.of(accessToken));
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return rs.getString("hmac_secret");
            }
        }
        return null;
    }

    public static String findHmacSecretByRefreshToken(String refreshToken) throws SQLException {
        String sql = "SELECT hmac_secret FROM sessions WHERE refresh_token = ? AND expires_at > CURRENT_TIMESTAMP AND hmac_secret IS NOT NULL";
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, com.pwp.core.auth.TokenHash.of(refreshToken));
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return rs.getString("hmac_secret");
            }
        }
        return null;
    }

    public static String findUuidByAccessToken(String accessToken) throws SQLException {
        String sql = "SELECT s.player_uuid, p.is_banned FROM sessions s JOIN players p ON s.player_uuid = p.uuid "
                    + "WHERE (s.access_token = ? OR s.token = ?) AND s.expires_at > CURRENT_TIMESTAMP";
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, com.pwp.core.auth.TokenHash.of(accessToken));
            ps.setString(2, com.pwp.core.auth.TokenHash.of(accessToken));
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next() && !rs.getBoolean("is_banned")) {
                    return rs.getString("player_uuid");
                }
            }
        }
        return null;
    }

    public static String findSessionKeyByAccessToken(String accessToken) throws SQLException {
        String sql = "SELECT session_key FROM sessions WHERE (access_token = ? OR token = ?) AND expires_at > CURRENT_TIMESTAMP";
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, com.pwp.core.auth.TokenHash.of(accessToken));
            ps.setString(2, com.pwp.core.auth.TokenHash.of(accessToken));
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return rs.getString("session_key");
            }
        }
        return null;
    }

    public static boolean refreshSession(String refreshToken, String newAccessToken, String newRefreshToken, String newSessionKey, String newHmacSecret) throws SQLException {
        String sql = "UPDATE sessions SET access_token = ?, token = ?, refresh_token = ?, session_key = ?, hmac_secret = ?, "
                    + "expires_at = DATE_ADD(CURRENT_TIMESTAMP, INTERVAL 7 DAY) "
                    + "WHERE refresh_token = ? AND expires_at > CURRENT_TIMESTAMP";
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, com.pwp.core.auth.TokenHash.of(newAccessToken));
            ps.setString(2, com.pwp.core.auth.TokenHash.of(newAccessToken));
            ps.setString(3, com.pwp.core.auth.TokenHash.of(newRefreshToken));
            ps.setString(4, newSessionKey);
            ps.setString(5, newHmacSecret);
            ps.setString(6, com.pwp.core.auth.TokenHash.of(refreshToken));
            return ps.executeUpdate() > 0;
        }
    }

    public static boolean updateHeartbeat(String accessToken) throws SQLException {
        String sql = "UPDATE sessions SET last_heartbeat = CURRENT_TIMESTAMP, "
                    + "expires_at = DATE_ADD(CURRENT_TIMESTAMP, INTERVAL 7 DAY) WHERE access_token = ? AND expires_at > CURRENT_TIMESTAMP";
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, com.pwp.core.auth.TokenHash.of(accessToken));
            return ps.executeUpdate() > 0;
        }
    }

    /** Закрыть все сессии игрока, кроме той, что с токеном {@code keepToken} (null — все). Сколько закрыто. */
    public static int deleteOtherSessions(String playerUuid, String keepToken) throws SQLException {
        if (keepToken == null || keepToken.isEmpty()) {
            String sql = "DELETE FROM sessions WHERE player_uuid = ?";
            try (Connection c = DatabaseManager.getConnection();
                 PreparedStatement ps = c.prepareStatement(sql)) {
                ps.setString(1, playerUuid);
                return ps.executeUpdate();
            }
        }
        String sql = "DELETE FROM sessions WHERE player_uuid = ? AND NOT (access_token <=> ? OR token <=> ?)";
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, playerUuid);
            ps.setString(2, com.pwp.core.auth.TokenHash.of(keepToken));
            ps.setString(3, com.pwp.core.auth.TokenHash.of(keepToken));
            return ps.executeUpdate();
        }
    }

    public static void deleteSessionsByUuid(String playerUuid) throws SQLException {
        String sql = "DELETE FROM sessions WHERE player_uuid = ?";
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, playerUuid);
            ps.executeUpdate();
        }
    }

    // ── 2FA Codes ────────────────────────────────────

    private static final SecureRandom RNG = new SecureRandom();

    public static String create2faCode(String playerUuid, String ip) throws SQLException {
        int code = RNG.nextInt(1000000);
        String codeStr = String.format("%06d", code);
        // действует только последний выданный код: прежние гасятся (иначе каждый повтор входа добавлял ещё один
        // живой код на перебор)
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "UPDATE twofa_codes SET used = TRUE WHERE player_uuid = ? AND used = FALSE")) {
            ps.setString(1, playerUuid);
            ps.executeUpdate();
        }
        String sql = "INSERT INTO twofa_codes (player_uuid, code, ip, expires_at) VALUES (?, ?, ?, DATE_ADD(CURRENT_TIMESTAMP, INTERVAL 5 MINUTE))";
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, playerUuid);
            ps.setString(2, codeStr);
            ps.setString(3, ip);
            ps.executeUpdate();
        }
        return codeStr;
    }

    /** Погасить все живые коды 2FA игрока (после TWOFA_MAX_WRONG неверных вводов — LoginGuard). */
    public static void burn2faCodes(String playerUuid) throws SQLException {
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "UPDATE twofa_codes SET used = TRUE WHERE player_uuid = ? AND used = FALSE")) {
            ps.setString(1, playerUuid);
            ps.executeUpdate();
        }
    }

    public static boolean validate2faCode(String playerUuid, String code) throws SQLException {
        String sql = "SELECT id FROM twofa_codes WHERE player_uuid = ? AND code = ? AND used = FALSE AND expires_at > CURRENT_TIMESTAMP ORDER BY id DESC LIMIT 1";
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, playerUuid);
            ps.setString(2, code);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    int id = rs.getInt("id");
                    try (PreparedStatement up = c.prepareStatement("UPDATE twofa_codes SET used = TRUE WHERE id = ?")) {
                        up.setInt(1, id);
                        up.executeUpdate();
                    }
                    return true;
                }
            }
        }
        return false;
    }

    // ── Password Resets ──────────────────────────────

    public static int createResetRequest(String uuid) throws SQLException {
        String sql = "INSERT INTO password_resets (player_uuid) VALUES (?)";
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, uuid);
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) return keys.getInt(1);
            }
        }
        return -1;
    }

    public static List<PasswordResetEntry> findPendingResets() throws SQLException {
        List<PasswordResetEntry> list = new ArrayList<>();
        String sql = "SELECT pr.*, p.nickname, p.login FROM password_resets pr JOIN players p ON pr.player_uuid = p.uuid WHERE pr.status = 'pending' ORDER BY pr.id DESC";
        try (Connection c = DatabaseManager.getConnection();
             Statement s = c.createStatement();
             ResultSet rs = s.executeQuery(sql)) {
            while (rs.next()) {
                PasswordResetEntry e = new PasswordResetEntry();
                e.id = rs.getInt("id");
                e.playerUuid = rs.getString("player_uuid");
                e.login = rs.getString("login");
                e.status = rs.getString("status");
                e.createdAt = rs.getString("created_at");
                list.add(e);
            }
        }
        return list;
    }

    public static void resolveReset(int id, String adminUuid, String status) throws SQLException {
        String sql = "UPDATE password_resets SET admin_uuid = ?, status = ?, resolved_at = CURRENT_TIMESTAMP WHERE id = ?";
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, adminUuid);
            ps.setString(2, status);
            ps.setInt(3, id);
            ps.executeUpdate();
        }
    }

    /** Последняя ОДОБРЕННАЯ заявка на сброс игрока (для set-password-after-reset). */
    public static PasswordResetEntry findApprovedReset(String uuid) throws SQLException {
        String sql = "SELECT pr.*, p.nickname, p.login FROM password_resets pr JOIN players p ON pr.player_uuid = p.uuid "
                + "WHERE pr.player_uuid = ? AND pr.status = 'approved' ORDER BY pr.id DESC LIMIT 1";
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, uuid);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    PasswordResetEntry e = new PasswordResetEntry();
                    e.id = rs.getInt("id");
                    e.playerUuid = rs.getString("player_uuid");
                    e.login = rs.getString("login");
                    e.status = rs.getString("status");
                    e.createdAt = rs.getString("created_at");
                    return e;
                }
            }
        }
        return null;
    }

    /** Заявка использована — новый пароль задан, повторный сброс не нужен. */
    public static void markResetUsed(int id) throws SQLException {
        String sql = "UPDATE password_resets SET status = 'used' WHERE id = ?";
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, id);
            ps.executeUpdate();
        }
    }

    // ── Logs ─────────────────────────────────────────

    // ── Auth Tokens (v2) ────────────────────────────
    private static final SecureRandom TOKEN_RNG = new SecureRandom();

    public static String createAuthToken(long accountId) throws SQLException {
        byte[] bytes = new byte[32];
        TOKEN_RNG.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        // Прежние токены не гасим: в auth_tokens лежат и игровые токены (GameTokens) — вход лаунчера на втором ПК
        // выбивал бы игру на первом. Убираем только истёкшие и отозванные. «Выйти везде» и смена пароля гасят все.
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "DELETE FROM auth_tokens WHERE account_id = ? AND (revoked = TRUE OR expires_at < NOW())")) {
            ps.setLong(1, accountId);
            ps.executeUpdate();
        }
        // Insert new token
        String sql = "INSERT INTO auth_tokens (account_id, token, expires_at) VALUES (?, ?, DATE_ADD(CURRENT_TIMESTAMP, INTERVAL 7 DAY))";
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setLong(1, accountId);
            ps.setString(2, com.pwp.core.auth.TokenHash.of(token));
            ps.executeUpdate();
        }
        return token;
    }

    /**
     * Игровой токен (волна 2, {@code GameTokens}): тот же {@code auth_tokens}, но другие токены аккаунта не гасятся
     * (вторая игра или вход с другого ПК не рвут идущую) — только просроченные. Сутки, продление — {@link
     * #findUuidByGameToken}.
     */
    public static String createGameToken(long accountId) throws SQLException {
        byte[] bytes = new byte[32];
        TOKEN_RNG.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        try (Connection c = DatabaseManager.getConnection()) {
            try (PreparedStatement del = c.prepareStatement(
                    "DELETE FROM auth_tokens WHERE account_id = ? AND (expires_at < CURRENT_TIMESTAMP OR revoked = TRUE)")) {
                del.setLong(1, accountId);
                del.executeUpdate();
            }
            try (PreparedStatement ps = c.prepareStatement("INSERT INTO auth_tokens (account_id, token, expires_at) "
                    + "VALUES (?, ?, DATE_ADD(CURRENT_TIMESTAMP, INTERVAL 1 DAY))")) {
                ps.setLong(1, accountId);
                ps.setString(2, com.pwp.core.auth.TokenHash.of(token));
                ps.executeUpdate();
            }
        }
        return token;
    }

    /**
     * uuid по игровому токену (не отозван, не истёк, игрок не забанен); каждое обращение продлевает его на сутки, но
     * не дальше 7 дней с выпуска — долгая игра и переходы лобби ↔ матч не рвутся, украденный токен не живёт вечно.
     */
    public static String findUuidByGameToken(String token) throws SQLException {
        String sql = "SELECT p.uuid, p.is_banned, a.id FROM auth_tokens a JOIN players p ON a.account_id = p.id "
                + "WHERE a.token = ? AND a.revoked = FALSE AND a.expires_at > CURRENT_TIMESTAMP";
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, com.pwp.core.auth.TokenHash.of(token));
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next() || rs.getBoolean("is_banned")) return null;
                String uuid = rs.getString(1);
                try (PreparedStatement up = c.prepareStatement("UPDATE auth_tokens SET last_used_at = CURRENT_TIMESTAMP, "
                        + "expires_at = LEAST(DATE_ADD(created_at, INTERVAL 7 DAY), DATE_ADD(CURRENT_TIMESTAMP, INTERVAL 1 DAY)) "
                        + "WHERE id = ?")) {
                    up.setLong(1, rs.getLong(3));
                    up.executeUpdate();
                }
                return uuid;
            }
        }
    }

    public static Player findByAuthToken(String token) throws SQLException {
        String sql = "SELECT p.*, a.id as aid, a.expires_at, a.revoked FROM auth_tokens a "
                + "JOIN players p ON a.account_id = p.id "
                + "WHERE a.token = ?";
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, com.pwp.core.auth.TokenHash.of(token));
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    boolean revoked = rs.getBoolean("revoked");
                    boolean expired = rs.getTimestamp("expires_at").before(new java.util.Date());
                    if (revoked || expired) return null;
                    // Update last_used
                    try (PreparedStatement up = c.prepareStatement(
                            "UPDATE auth_tokens SET last_used_at = CURRENT_TIMESTAMP WHERE token = ?")) {
                        up.setString(1, com.pwp.core.auth.TokenHash.of(token));
                        up.executeUpdate();
                    }
                    return mapPlayer(rs);
                }
            }
        }
        return null;
    }

    public static void revokeAllForAccount(long accountId) throws SQLException {
        String sql = "UPDATE auth_tokens SET revoked = TRUE WHERE account_id = ? AND revoked = FALSE";
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setLong(1, accountId);
            ps.executeUpdate();
        }
    }

    public static void revokeToken(String token) throws SQLException {
        String sql = "UPDATE auth_tokens SET revoked = TRUE WHERE token = ?";
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, com.pwp.core.auth.TokenHash.of(token));
            ps.executeUpdate();
        }
    }

    public static void log(String playerUuid, String action, String ip, String details) throws SQLException {
        String sql = "INSERT INTO player_logs (player_uuid, action, ip, details) VALUES (?, ?, ?, ?)";
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, playerUuid);
            ps.setString(2, action);
            ps.setString(3, ip);
            ps.setString(4, details);
            ps.executeUpdate();
        }
    }

    public static List<LogEntry> getLogs(int limit, int offset) throws SQLException {
        List<LogEntry> list = new ArrayList<>();
        String sql = "SELECT pl.*, p.login FROM player_logs pl LEFT JOIN players p ON pl.player_uuid = p.uuid ORDER BY pl.id DESC LIMIT ? OFFSET ?";
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, Math.min(limit, 100));
            ps.setInt(2, offset);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    LogEntry e = new LogEntry();
                    e.id = rs.getInt("id");
                    e.playerUuid = rs.getString("player_uuid");
                    e.login = rs.getString("login");
                    e.action = rs.getString("action");
                    e.ip = rs.getString("ip");
                    e.details = rs.getString("details");
                    e.createdAt = rs.getString("created_at");
                    list.add(e);
                }
            }
        }
        return list;
    }

    // ── Broadcast ────────────────────────────────────

    public static List<Long> getTelegramIdsForBroadcast() throws SQLException {
        List<Long> ids = new ArrayList<>();
        String sql = "SELECT telegram_id FROM players WHERE is_banned = FALSE AND telegram_id IS NOT NULL";
        try (Connection c = DatabaseManager.getConnection();
             Statement s = c.createStatement();
             ResultSet rs = s.executeQuery(sql)) {
            while (rs.next()) ids.add(rs.getLong(1));
        }
        return ids;
    }

    public static int countAccounts() throws SQLException {
        String sql = "SELECT COUNT(*) FROM players WHERE login IS NOT NULL";
        try (Connection c = DatabaseManager.getConnection();
             Statement s = c.createStatement();
             ResultSet rs = s.executeQuery(sql)) {
            if (rs.next()) return rs.getInt(1);
        }
        return 0;
    }

    // ── Find any player by query ─────────────────────
    public static Player findAny(String query) throws SQLException {
        Player p = findByLogin(query);
        if (p != null) return p;
        p = findByUuid(query);
        if (p != null) return p;
        p = findByNickname(query);
        if (p != null) return p;
        p = findByEmail(query);
        if (p != null) return p;
        try { return findByTelegramId(Long.parseLong(query)); } catch (Exception ignored) { PWP_LOG.warn("PlayerRepository.findAny: исключение", ignored); }
        return null;
    }

    public static class PasswordResetEntry {
        public int id;
        public String playerUuid;
        public String login;
        public String status;
        public String createdAt;
    }

    public static class LogEntry {
        public int id;
        public String playerUuid;
        public String login;
        public String action;
        public String ip;
        public String details;
        public String createdAt;
    }

    /**
     * Место игрока: 1 + сколько игроков строго лучше. Подзапрос объявляет СВОИ псевдонимы {@code ps}/{@code px}:
     * без них MySQL брал {@code ps} внешнего запроса, условие становилось «значение > само себя» и место было
     * всегда 1 (баг до 26.11.2026 — на сайте и в профиле у всех №1).
     */
    /**
     * Кто в топах и рекордах: только проверенные аккаунты (Telegram 1 к 1, {@code AccountTrust.Feature.LEADERBOARDS}).
     * Статистика непроверенного копится как у всех и появится в топах сразу после привязки. Псевдоним {@code p} — players.
     */
    public static final String RANKED = "p.telegram_id IS NOT NULL";

    static String rankSql(String column) {
        return "SELECT 1 + COUNT(*) AS rank FROM player_stats ps "
                + "JOIN player_xp px ON ps.uuid = px.uuid "
                + "JOIN players p ON p.uuid = ps.uuid "
                + "WHERE " + RANKED + " AND " + column + " > (SELECT " + column + " FROM player_stats ps "
                + "JOIN player_xp px ON ps.uuid = px.uuid WHERE ps.uuid = ?)";
    }

    static String rankColumn(String orderBy) {
        return ORDER_BY_COLUMNS.getOrDefault(orderBy, "ps.kills");
    }

    /** Место в топе; -1 — не в топе (нет статистики или аккаунт не проверен). */
    public static int getPlayerRank(String uuid, String orderBy) throws SQLException {
        if (!isVerified(uuid)) return -1;
        String column = ORDER_BY_COLUMNS.getOrDefault(orderBy, "ps.kills");
        String sql = rankSql(column);
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, uuid);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return rs.getInt("rank");
            }
        }
        return -1;
    }

    /** Сколько игроков в топе (проверенные со статистикой) — «из N» к списку и месту. */
    public static long getRankedCount() throws SQLException {
        String sql = "SELECT COUNT(*) FROM players p JOIN player_stats ps ON ps.uuid = p.uuid WHERE " + RANKED;
        try (Connection c = DatabaseManager.getConnection();
             Statement s = c.createStatement();
             ResultSet rs = s.executeQuery(sql)) {
            if (rs.next()) return rs.getLong(1);
        }
        return 0;
    }

    public static long getPlayerCount() throws SQLException {
        String sql = "SELECT COUNT(*) FROM players";
        try (Connection c = DatabaseManager.getConnection();
             Statement s = c.createStatement();
             ResultSet rs = s.executeQuery(sql)) {
            if (rs.next()) return rs.getLong(1);
        }
        return 0;
    }

    public static int getTodayPlayerCount() throws SQLException {
        String sql = "SELECT COUNT(*) FROM players WHERE DATE(last_join) = CURDATE()";
        try (Connection c = DatabaseManager.getConnection();
             Statement s = c.createStatement();
             ResultSet rs = s.executeQuery(sql)) {
            if (rs.next()) return rs.getInt(1);
        }
        return 0;
    }

    public static long getTotalPlaytimeHours() throws SQLException {
        String sql = "SELECT COALESCE(SUM(playtime_seconds), 0) / 3600 FROM player_stats";
        try (Connection c = DatabaseManager.getConnection();
             Statement s = c.createStatement();
             ResultSet rs = s.executeQuery(sql)) {
            if (rs.next()) return rs.getLong(1);
        }
        return 0;
    }

    public static long getTotalKills() throws SQLException {
        String sql = "SELECT COALESCE(SUM(kills), 0) FROM player_stats";
        try (Connection c = DatabaseManager.getConnection();
             Statement s = c.createStatement();
             ResultSet rs = s.executeQuery(sql)) {
            if (rs.next()) return rs.getLong(1);
        }
        return 0;
    }

    public static long getTotalVehiclesDestroyed() throws SQLException {
        String sql = "SELECT COALESCE(SUM(vehicles_destroyed), 0) FROM player_stats";
        try (Connection c = DatabaseManager.getConnection();
             Statement s = c.createStatement();
             ResultSet rs = s.executeQuery(sql)) {
            if (rs.next()) return rs.getLong(1);
        }
        return 0;
    }

    public static long getTotalCaptures() throws SQLException {
        String sql = "SELECT COALESCE(SUM(captures), 0) FROM player_stats";
        try (Connection c = DatabaseManager.getConnection();
             Statement s = c.createStatement();
             ResultSet rs = s.executeQuery(sql)) {
            if (rs.next()) return rs.getLong(1);
        }
        return 0;
    }

    private static Player mapPlayer(ResultSet rs) throws SQLException {
        Player p = new Player();
        p.accountId = rs.getLong("id");
        p.uuid = rs.getString("uuid");
        p.nickname = rs.getString("nickname");
        p.login = rs.getString("login");
        p.email = rs.getString("email");
        p.passwordHash = rs.getString("password_hash");
        p.telegramId = (Long) rs.getObject("telegram_id");
        p.hwid = rs.getString("hwid");
        p.privacyPolicyAccepted = rs.getBoolean("privacy_policy_accepted");
        p.launcher2faEnabled = rs.getBoolean("launcher_2fa_enabled");
        p.firstJoin = rs.getString("first_join");
        p.lastJoin = rs.getString("last_join");
        p.lastIp = rs.getString("last_ip");
        p.role = rs.getString("role");
        p.isBanned = rs.getBoolean("is_banned");
        p.banReason = rs.getString("ban_reason");
        p.bannedUntil = rs.getString("banned_until");
        return p;
    }

    private static PlayerStats mapStats(ResultSet rs) throws SQLException {
        PlayerStats s = new PlayerStats();
        s.uuid = rs.getString("uuid");
        s.kills = rs.getInt("kills");
        s.deaths = rs.getInt("deaths");
        s.assists = rs.getInt("assists");
        s.wins = rs.getInt("wins");
        s.losses = rs.getInt("losses");
        s.playtimeSeconds = rs.getLong("playtime_seconds");
        s.shotsFired = rs.getInt("shots_fired");
        s.shotsHit = rs.getInt("shots_hit");
        s.revives = rs.getInt("revives");
        s.vehicleKills = rs.getInt("vehicle_kills");
        s.captures = rs.getInt("captures");
        s.damageDealt = rs.getDouble("damage_dealt");
        s.healingDone = rs.getDouble("healing_done");
        s.suppliesDelivered = rs.getInt("supplies_delivered");
        s.longestKill = rs.getDouble("longest_kill");
        s.bestKillStreak = rs.getInt("best_kill_streak");
        s.matchesPlayed = rs.getInt("matches_played");
        s.vehiclesDestroyed = rs.getInt("vehicles_destroyed");
        s.airVehiclesDestroyed = rs.getInt("air_vehicles_destroyed");
        s.teamKills = rs.getInt("team_kills");
        s.currentWinStreak = rs.getInt("current_win_streak");
        s.bestWinStreak = rs.getInt("best_win_streak");
        s.survivalTime = rs.getLong("survival_time");
        s.headshots = rs.getInt("headshots");
        s.buildTicks = rs.getInt("build_ticks");
        s.fobsBuilt = rs.getInt("fobs_built");
        s.ralliesPlaced = rs.getInt("rallies_placed");
        s.spawnsOn = rs.getInt("spawns_on");
        s.fobKills = rs.getInt("fob_kills");
        s.rallyKills = rs.getInt("rally_kills");
        s.defends = rs.getInt("defends");
        s.transports = rs.getInt("transports");
        s.vehicleAssists = rs.getInt("vehicle_assists");
        return s;
    }
    /** Снимает HWID- и IP-баны игрока (полный разбан устройства). */
    public static void clearBans(String playerUuid) throws SQLException {
        String hwid = null, lastIp = null;
        String sql = "SELECT hwid, last_ip FROM players WHERE uuid = ?";
        try (Connection c = DatabaseManager.getConnection(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, playerUuid);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    hwid = rs.getString("hwid");
                    lastIp = rs.getString("last_ip");
                }
            }
        }
        if (hwid != null && !hwid.isEmpty()) {
            try (Connection c = DatabaseManager.getConnection(); PreparedStatement ps = c.prepareStatement("DELETE FROM hwid_bans WHERE hwid = ?")) {
                ps.setString(1, hwid);
                ps.executeUpdate();
            }
        }
        if (lastIp != null && !lastIp.isEmpty()) {
            try (Connection c = DatabaseManager.getConnection(); PreparedStatement ps = c.prepareStatement("DELETE FROM ip_blocks WHERE ip = ?")) {
                ps.setString(1, lastIp);
                ps.executeUpdate();
            }
        }
    }
}