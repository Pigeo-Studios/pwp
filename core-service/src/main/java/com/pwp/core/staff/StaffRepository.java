package com.pwp.core.staff;

import com.pwp.api.security.AccessLevel;
import com.pwp.api.security.StaffPerm;
import com.pwp.api.security.StaffPermTable;
import com.pwp.core.db.DatabaseManager;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Данные персонала в core: переопределения таблицы прав ({@code staff_permissions}), общий журнал действий игры и
 * сайта ({@code staff_audit} — переживает снятие матча, папку которого лобби стирает) и заметки о игроке
 * ({@code staff_notes}, игроку не видны). Таблицы — {@link #TABLES} (тот же SQL в {@code sql/schema.sql}).
 */
public final class StaffRepository {
    private static final Logger LOG = LoggerFactory.getLogger(StaffRepository.class);

    public static final String[] TABLES = {
        "CREATE TABLE IF NOT EXISTS staff_permissions ("
                + "perm VARCHAR(48) PRIMARY KEY, "
                + "min_role VARCHAR(16) NOT NULL, "
                + "updated_by VARCHAR(64) NOT NULL DEFAULT '', "
                + "updated_at BIGINT NOT NULL DEFAULT 0)",
        "CREATE TABLE IF NOT EXISTS staff_audit ("
                + "id BIGINT AUTO_INCREMENT PRIMARY KEY, "
                + "at BIGINT NOT NULL, "
                + "actor VARCHAR(64) NOT NULL, "
                + "actor_name VARCHAR(32) NOT NULL DEFAULT '', "
                + "source VARCHAR(16) NOT NULL, "
                + "server VARCHAR(32) NOT NULL DEFAULT '', "
                + "action VARCHAR(96) NOT NULL, "
                + "target VARCHAR(64) NOT NULL DEFAULT '', "
                + "details VARCHAR(512) NOT NULL DEFAULT '', "
                + "result VARCHAR(16) NOT NULL, "
                + "INDEX idx_sa_at (at), "
                + "INDEX idx_sa_actor (actor), "
                + "INDEX idx_sa_target (target))",
        "CREATE TABLE IF NOT EXISTS staff_notes ("
                + "id BIGINT AUTO_INCREMENT PRIMARY KEY, "
                + "player_uuid VARCHAR(36) NOT NULL, "
                + "author VARCHAR(64) NOT NULL, "
                + "author_name VARCHAR(32) NOT NULL DEFAULT '', "
                + "text VARCHAR(500) NOT NULL, "
                + "created_at BIGINT NOT NULL, "
                + "INDEX idx_sn_player (player_uuid))"
    };

    private StaffRepository() {}

    // ---------------------------------------------------------------- права

    /** Перечитать переопределения и поставить действующую таблицу процесса. Ошибка БД — остаются прежние. */
    public static StaffPermTable reloadPermissions() {
        Map<String, String> raw = new LinkedHashMap<>();
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement("SELECT perm, min_role FROM staff_permissions");
                ResultSet rs = ps.executeQuery()) {
            while (rs.next()) raw.put(rs.getString(1), rs.getString(2));
        } catch (SQLException e) {
            LOG.warn("Права персонала: переопределения не прочитаны, остаются прежние", e);
            return StaffPermTable.current();
        }
        StaffPermTable t = StaffPermTable.of(raw);
        StaffPermTable.install(t);
        return t;
    }

    /** Поставить роль праву ({@code null} — вернуть умолчание). Ложь — переопределение недопустимо. */
    public static boolean setPermission(StaffPerm perm, AccessLevel role, String by) throws SQLException {
        try (Connection c = DatabaseManager.getConnection()) {
            if (role == null || role == perm.defaultRole) {
                try (PreparedStatement ps = c.prepareStatement("DELETE FROM staff_permissions WHERE perm = ?")) {
                    ps.setString(1, perm.id);
                    ps.executeUpdate();
                }
            } else {
                if (!StaffPermTable.accepts(perm, role)) return false;
                try (PreparedStatement ps = c.prepareStatement(
                        "INSERT INTO staff_permissions (perm, min_role, updated_by, updated_at) VALUES (?, ?, ?, ?) "
                                + "ON DUPLICATE KEY UPDATE min_role = VALUES(min_role), "
                                + "updated_by = VALUES(updated_by), updated_at = VALUES(updated_at)")) {
                    ps.setString(1, perm.id);
                    ps.setString(2, role.name());
                    ps.setString(3, clip(by, 64));
                    ps.setLong(4, System.currentTimeMillis());
                    ps.executeUpdate();
                }
            }
        }
        reloadPermissions();
        return true;
    }

    // ---------------------------------------------------------------- журнал

    public record AuditEntry(
            long at,
            String actor,
            String actorName,
            String source,
            String server,
            String action,
            String target,
            String details,
            String result) {}

    /** Записать действие; сбой БД — в лог core, действие не отменяется. */
    public static void audit(AuditEntry e) {
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement(
                        "INSERT INTO staff_audit (at, actor, actor_name, source, server, action, target, details, result) "
                                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
            ps.setLong(1, e.at() > 0 ? e.at() : System.currentTimeMillis());
            ps.setString(2, clip(e.actor(), 64));
            ps.setString(3, clip(e.actorName(), 32));
            ps.setString(4, clip(e.source(), 16));
            ps.setString(5, clip(e.server(), 32));
            ps.setString(6, clip(e.action(), 96));
            ps.setString(7, clip(e.target(), 64));
            ps.setString(8, clip(e.details(), 512));
            ps.setString(9, clip(e.result(), 16));
            ps.executeUpdate();
        } catch (SQLException ex) {
            LOG.warn("Журнал персонала: запись {} не сохранена", e.action(), ex);
        }
    }

    /** Журнал, новые сверху; фильтры пустые — без фильтра. */
    public static List<Map<String, Object>> auditList(String actor, String target, String action, int limit)
            throws SQLException {
        StringBuilder sql = new StringBuilder("SELECT * FROM staff_audit WHERE 1=1");
        List<String> args = new ArrayList<>();
        if (actor != null && !actor.isBlank()) {
            sql.append(" AND (actor = ? OR actor_name = ?)");
            args.add(actor.trim());
            args.add(actor.trim());
        }
        if (target != null && !target.isBlank()) {
            sql.append(" AND target = ?");
            args.add(target.trim());
        }
        if (action != null && !action.isBlank()) {
            sql.append(" AND action LIKE ?");
            args.add(action.trim().replace("%", "") + "%");
        }
        sql.append(" ORDER BY id DESC LIMIT ?");
        List<Map<String, Object>> out = new ArrayList<>();
        try (Connection c = DatabaseManager.getConnection(); PreparedStatement ps = c.prepareStatement(sql.toString())) {
            int i = 1;
            for (String a : args) ps.setString(i++, a);
            ps.setInt(i, Math.max(1, Math.min(500, limit)));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("id", rs.getLong("id"));
                    m.put("at", rs.getLong("at"));
                    m.put("actor", rs.getString("actor"));
                    m.put("actorName", rs.getString("actor_name"));
                    m.put("source", rs.getString("source"));
                    m.put("server", rs.getString("server"));
                    m.put("action", rs.getString("action"));
                    m.put("target", rs.getString("target"));
                    m.put("details", rs.getString("details"));
                    m.put("result", rs.getString("result"));
                    out.add(m);
                }
            }
        }
        return out;
    }

    /** Сводка смены: успешные действия исполнителя за {@code sinceMs} по первому слову действия. */
    public static Map<String, Long> summary(String actor, long sinceMs) throws SQLException {
        Map<String, Long> out = new LinkedHashMap<>();
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement(
                        "SELECT SUBSTRING_INDEX(action, '.', 1) AS g, COUNT(*) FROM staff_audit "
                                + "WHERE (actor = ? OR actor_name = ?) AND at >= ? AND result = 'OK' GROUP BY g")) {
            ps.setString(1, actor);
            ps.setString(2, actor);
            ps.setLong(3, sinceMs);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) out.put(rs.getString(1), rs.getLong(2));
            }
        }
        return out;
    }

    // ---------------------------------------------------------------- заметки

    public static long addNote(String playerUuid, String author, String authorName, String text) throws SQLException {
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement(
                        "INSERT INTO staff_notes (player_uuid, author, author_name, text, created_at) "
                                + "VALUES (?, ?, ?, ?, ?)",
                        java.sql.Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, playerUuid);
            ps.setString(2, clip(author, 64));
            ps.setString(3, clip(authorName, 32));
            ps.setString(4, clip(text, 500));
            ps.setLong(5, System.currentTimeMillis());
            ps.executeUpdate();
            try (ResultSet rs = ps.getGeneratedKeys()) {
                return rs.next() ? rs.getLong(1) : 0;
            }
        }
    }

    public static List<Map<String, Object>> notes(String playerUuid, int limit) throws SQLException {
        List<Map<String, Object>> out = new ArrayList<>();
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement(
                        "SELECT id, author_name, text, created_at FROM staff_notes WHERE player_uuid = ? "
                                + "ORDER BY id DESC LIMIT ?")) {
            ps.setString(1, playerUuid);
            ps.setInt(2, Math.max(1, Math.min(200, limit)));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("id", rs.getLong("id"));
                    m.put("author", rs.getString("author_name"));
                    m.put("text", rs.getString("text"));
                    m.put("createdAt", rs.getLong("created_at"));
                    out.add(m);
                }
            }
        }
        return out;
    }

    static String clip(String s, int max) {
        if (s == null) return "";
        String t = s.trim();
        return t.length() > max ? t.substring(0, max) : t;
    }
}
