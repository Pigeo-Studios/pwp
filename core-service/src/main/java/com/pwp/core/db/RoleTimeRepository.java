package com.pwp.core.db;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Время игры ролями (фича 9 AAS, ранги ролей) — таблица {@code player_role_time}: секунды на роли (ключ роли без
 * фракции, {@code RoleRank.roleKey}). Начисляет запись матча ({@code MatchController}); ранг — {@code RoleRank}.
 */
public final class RoleTimeRepository {
    private RoleTimeRepository() {}

    /** Прибавить секунды роли игроку (новая строка или сумма). */
    public static void add(String uuid, String role, long seconds) throws SQLException {
        if (uuid == null || role == null || role.isEmpty() || seconds <= 0) return;
        String sql = "INSERT INTO player_role_time (player_uuid, role, seconds) VALUES (?, ?, ?) "
                + "ON DUPLICATE KEY UPDATE seconds = seconds + VALUES(seconds)";
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, uuid);
            ps.setString(2, role);
            ps.setLong(3, seconds);
            ps.executeUpdate();
        }
    }

    /** Роль → секунды игрока (по убыванию времени). */
    public static Map<String, Long> byPlayer(String uuid) throws SQLException {
        Map<String, Long> out = new LinkedHashMap<>();
        String sql = "SELECT role, seconds FROM player_role_time WHERE player_uuid = ? ORDER BY seconds DESC";
        try (Connection c = DatabaseManager.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, uuid);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) out.put(rs.getString("role"), rs.getLong("seconds"));
            }
        }
        return out;
    }
}
