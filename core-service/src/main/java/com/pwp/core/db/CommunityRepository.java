package com.pwp.core.db;

import java.sql.*;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Публичный сервер (этап 10 ROADMAP; жалобы — {@link ReportRepository}): история наказаний для
 * админ-панели ({@code punishment_history} — таблица старая, писали только баны), привязка Discord
 * ({@code discord_links}) и публичный банлист для сайта. Таблицы создаёт {@code DatabaseManager}.
 */
public class CommunityRepository {

    // ---------------------------------------------------------------- наказания

    /** Последние {@code limit} записей игрока (новые сверху): type, reason, admin, minutes, created, expires. */
    public static List<Map<String, Object>> punishments(String uuid, int limit) throws SQLException {
        String sql = "SELECT ph.id, ph.type, ph.category, ph.reason, ph.duration_minutes, ph.created_at, ph.expires_at, p.nickname AS admin "
                + "FROM punishment_history ph LEFT JOIN players p ON p.uuid = ph.admin_uuid "
                + "WHERE ph.player_uuid = ? ORDER BY ph.id DESC LIMIT ?";
        List<Map<String, Object>> out = new ArrayList<>();
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, uuid);
            ps.setInt(2, limit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("id", rs.getLong("id"));
                    m.put("type", rs.getString("type"));
                    m.put("category", rs.getString("category"));
                    m.put("reason", rs.getString("reason"));
                    int min = rs.getInt("duration_minutes");
                    m.put("minutes", rs.wasNull() ? null : min);
                    m.put("admin", rs.getString("admin"));
                    Timestamp created = rs.getTimestamp("created_at");
                    Timestamp expires = rs.getTimestamp("expires_at");
                    m.put("createdAt", created == null ? 0 : created.getTime());
                    m.put("expiresAt", expires == null ? 0 : expires.getTime());
                    out.add(m);
                }
            }
        }
        return out;
    }

    /**
     * Активные баны (последняя запись BAN/UNBAN игрока — BAN и не истёк) — для сайта, без uuid/IP и без текста
     * причины: его набирает модератор (бывают детали античита, чужие ники).
     */
    public static List<Map<String, Object>> activeBans(int limit) throws SQLException {
        String sql = "SELECT p.nickname, ph.created_at, ph.expires_at FROM punishment_history ph "
                + "JOIN (SELECT player_uuid, MAX(id) AS max_id FROM punishment_history "
                + "      WHERE type IN ('BAN', 'UNBAN') GROUP BY player_uuid) m ON ph.id = m.max_id "
                + "JOIN players p ON p.uuid = ph.player_uuid "
                + "WHERE ph.type = 'BAN' AND (ph.expires_at IS NULL OR ph.expires_at > NOW()) "
                + "ORDER BY ph.id DESC LIMIT ?";
        List<Map<String, Object>> out = new ArrayList<>();
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, limit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("nickname", rs.getString("nickname"));
                    Timestamp created = rs.getTimestamp("created_at");
                    Timestamp expires = rs.getTimestamp("expires_at");
                    m.put("createdAt", created == null ? 0 : created.getTime());
                    m.put("expiresAt", expires == null ? 0 : expires.getTime());
                    out.add(m);
                }
            }
        }
        return out;
    }

    // ---------------------------------------------------------------- Discord

    public static void linkDiscord(String uuid, String discordId, long now) throws SQLException {
        try (Connection c = DatabaseManager.getConnection()) {
            // один Discord — один аккаунт: старую привязку этого Discord снимаем
            try (PreparedStatement del = c.prepareStatement("DELETE FROM discord_links WHERE discord_id = ? AND uuid <> ?")) {
                del.setString(1, discordId);
                del.setString(2, uuid);
                del.executeUpdate();
            }
            try (PreparedStatement ps = c.prepareStatement(
                    "INSERT INTO discord_links (uuid, discord_id, linked_at) VALUES (?, ?, ?) "
                            + "ON DUPLICATE KEY UPDATE discord_id = VALUES(discord_id), linked_at = VALUES(linked_at)")) {
                ps.setString(1, uuid);
                ps.setString(2, discordId);
                ps.setLong(3, now);
                ps.executeUpdate();
            }
        }
    }

    /** {@code column} — "uuid" или "discord_id". Возвращает {uuid, nickname, discordId, linkedAt} или null. */
    public static Map<String, Object> findLink(String column, String value) throws SQLException {
        if (!column.equals("uuid") && !column.equals("discord_id")) throw new IllegalArgumentException(column);
        String sql = "SELECT d.uuid, d.discord_id, d.linked_at, p.nickname FROM discord_links d "
                + "LEFT JOIN players p ON p.uuid = d.uuid WHERE d." + column + " = ?";
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, value);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return null;
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("uuid", rs.getString("uuid"));
                m.put("nickname", rs.getString("nickname"));
                m.put("discordId", rs.getString("discord_id"));
                m.put("linkedAt", rs.getLong("linked_at"));
                return m;
            }
        }
    }
}
