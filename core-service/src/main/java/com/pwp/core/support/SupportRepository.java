package com.pwp.core.support;

import com.pwp.api.support.SupportGoal;
import com.pwp.api.support.SupportRules;
import com.pwp.core.db.DatabaseManager;
import com.pwp.core.db.MatchHistorySchema;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;

/**
 * «Поддержка PWP» в базе ({@code docs/SUPPORT.md}, {@code sql/migration_add_support.sql}): статус игрока
 * ({@code player_support}: срок «до» каждой ступени, стаж в месяцах, согласие на стену благодарности) и цель сбора по месяцам
 * ({@code support_goal}, суммы в центах). Правила сроков и цели — pwp-logic {@link SupportRules}/{@link SupportGoal}.
 * Колонка {@code players.donate_tier} больше не читается (данные не удаляются без «ок» владельца).
 */
public final class SupportRepository {
    private SupportRepository() {}

    /** Таблицы — создаёт {@link DatabaseManager} при старте. */
    public static String[] tables() {
        return new String[] {
            "CREATE TABLE IF NOT EXISTS player_support ("
                    + "uuid VARCHAR(36) PRIMARY KEY, "
                    + "until_1 BIGINT NOT NULL DEFAULT 0, "
                    + "until_2 BIGINT NOT NULL DEFAULT 0, "
                    + "until_3 BIGINT NOT NULL DEFAULT 0, "
                    + "months INT NOT NULL DEFAULT 0, "
                    + "on_wall TINYINT NOT NULL DEFAULT 0, "
                    + "updated_at BIGINT NOT NULL DEFAULT 0)",
            "CREATE TABLE IF NOT EXISTS support_goal ("
                    + "month CHAR(7) PRIMARY KEY, "
                    + "target_cents BIGINT NOT NULL DEFAULT 0, "
                    + "raised_cents BIGINT NOT NULL DEFAULT 0, "
                    + "reward VARCHAR(64) NOT NULL DEFAULT '', "
                    + "updated_at BIGINT NOT NULL DEFAULT 0)",
            // переключатели программы (пока один: free_tier — «Всем всё», ступень эффектов лобби для всех)
            "CREATE TABLE IF NOT EXISTS support_config ("
                    + "k VARCHAR(32) PRIMARY KEY, "
                    + "v INT NOT NULL DEFAULT 0, "
                    + "updated_by VARCHAR(32) NOT NULL DEFAULT '', "
                    + "updated_at BIGINT NOT NULL DEFAULT 0)"
        };
    }

    /** Переключатель программы (нет записи — 0). */
    public static int config(String key) throws SQLException {
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement("SELECT v FROM support_config WHERE k = ?")) {
            ps.setString(1, key);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

    public static void setConfig(String key, int value, String by, long now) throws SQLException {
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement(
                        "REPLACE INTO support_config (k, v, updated_by, updated_at) VALUES (?, ?, ?, ?)")) {
            ps.setString(1, key);
            ps.setInt(2, value);
            ps.setString(3, by == null ? "" : (by.length() > 32 ? by.substring(0, 32) : by));
            ps.setLong(4, now);
            ps.executeUpdate();
        }
    }

    /** Статус игрока (нет записи — {@link SupportRules.State#NONE}). */
    public static SupportRules.State get(String uuid) throws SQLException {
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement(
                        "SELECT until_1, until_2, until_3, months FROM player_support WHERE uuid = ?")) {
            ps.setString(1, uuid);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next()
                        ? new SupportRules.State(rs.getLong(1), rs.getLong(2), rs.getLong(3), rs.getInt(4))
                        : SupportRules.State.NONE;
            }
        }
    }

    public static void save(String uuid, SupportRules.State s, long now) throws SQLException {
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement(
                        "INSERT INTO player_support (uuid, until_1, until_2, until_3, months, updated_at) "
                                + "VALUES (?, ?, ?, ?, ?, ?) ON DUPLICATE KEY UPDATE until_1 = VALUES(until_1), "
                                + "until_2 = VALUES(until_2), until_3 = VALUES(until_3), months = VALUES(months), "
                                + "updated_at = VALUES(updated_at)")) {
            ps.setString(1, uuid);
            ps.setLong(2, s.until1());
            ps.setLong(3, s.until2());
            ps.setLong(4, s.until3());
            ps.setInt(5, s.months());
            ps.setLong(6, now);
            ps.executeUpdate();
        }
    }

    /** Согласен ли игрок быть на стене благодарности. */
    public static boolean onWall(String uuid) throws SQLException {
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement("SELECT on_wall FROM player_support WHERE uuid = ?")) {
            ps.setString(1, uuid);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getInt(1) != 0;
            }
        }
    }

    public static void setWall(String uuid, boolean on, long now) throws SQLException {
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement(
                        "INSERT INTO player_support (uuid, on_wall, updated_at) VALUES (?, ?, ?) "
                                + "ON DUPLICATE KEY UPDATE on_wall = VALUES(on_wall), updated_at = VALUES(updated_at)")) {
            ps.setString(1, uuid);
            ps.setInt(2, on ? 1 : 0);
            ps.setLong(3, now);
            ps.executeUpdate();
        }
    }

    /** Строка списка: ник, статус (сроки ступеней и стаж), согласие на стену. */
    public record Row(String uuid, String nickname, SupportRules.State state, boolean onWall) {}

    /** Все, кто хоть раз поддерживал (для модерации), — сначала действующие, по сроку. */
    public static List<Row> supporters(int limit) throws SQLException {
        return rows("WHERE s.months > 0 ORDER BY GREATEST(s.until_1, s.until_2, s.until_3) DESC, s.months DESC LIMIT ?",
                limit);
    }

    /** Стена благодарности: только с согласия, по стажу (без uuid наружу — это делает вызывающий). */
    public static List<Row> wall(int limit) throws SQLException {
        return rows("WHERE s.months > 0 AND s.on_wall = 1 ORDER BY s.months DESC, p.nickname LIMIT ?", limit);
    }

    private static List<Row> rows(String tail, int limit) throws SQLException {
        List<Row> out = new ArrayList<>();
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement(
                        "SELECT s.uuid, p.nickname, s.until_1, s.until_2, s.until_3, s.months, s.on_wall "
                                + "FROM player_support s "
                                + "JOIN players p ON p.uuid = s.uuid " + tail)) {
            ps.setInt(1, Math.max(1, Math.min(500, limit)));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    SupportRules.State st =
                            new SupportRules.State(rs.getLong(3), rs.getLong(4), rs.getLong(5), rs.getInt(6));
                    out.add(new Row(rs.getString(1), rs.getString(2), st, rs.getInt(7) != 0));
                }
            }
        }
        return out;
    }

    /** Сколько поддерживают сейчас. */
    public static int activeCount(long now) throws SQLException {
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement(
                        "SELECT COUNT(*) FROM player_support WHERE until_1 > ? OR until_2 > ? OR until_3 > ?")) {
            ps.setLong(1, now);
            ps.setLong(2, now);
            ps.setLong(3, now);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

    /** Цель месяца; не задана — null. */
    public static SupportGoal.Goal goal(String month) throws SQLException {
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement(
                        "SELECT target_cents, raised_cents, reward FROM support_goal WHERE month = ?")) {
            ps.setString(1, month);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? new SupportGoal.Goal(month, rs.getLong(1), rs.getLong(2), rs.getString(3)) : null;
            }
        }
    }

    public static void saveGoal(SupportGoal.Goal g, long now) throws SQLException {
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement(
                        "INSERT INTO support_goal (month, target_cents, raised_cents, reward, updated_at) "
                                + "VALUES (?, ?, ?, ?, ?) ON DUPLICATE KEY UPDATE target_cents = VALUES(target_cents), "
                                + "raised_cents = VALUES(raised_cents), reward = VALUES(reward), "
                                + "updated_at = VALUES(updated_at)")) {
            ps.setString(1, g.month());
            ps.setLong(2, g.targetCents());
            ps.setLong(3, g.raisedCents());
            ps.setString(4, g.reward());
            ps.setLong(5, now);
            ps.executeUpdate();
        }
    }

    /** Люди (не болванчики), сыгравшие матч с момента {@code from} — им награда закрытой цели. */
    public static List<String> playedSince(Timestamp from) throws SQLException {
        List<String> out = new ArrayList<>();
        String sql = "SELECT DISTINCT mp.uuid FROM match_players mp JOIN match_history mh ON mh."
                + MatchHistorySchema.id() + " = mp.match_id JOIN players p ON p.uuid = mp.uuid "
                + "WHERE mh.ended_at >= ? AND p.nickname NOT LIKE 'BOT\\_%'";
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setTimestamp(1, from);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) out.add(rs.getString(1));
            }
        }
        return out;
    }
}
