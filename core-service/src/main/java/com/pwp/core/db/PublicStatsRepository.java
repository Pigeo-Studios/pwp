package com.pwp.core.db;

import com.pwp.api.progress.StatModes;
import com.pwp.core.api.PublicStats;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Чтения для публичной статистики сайта (этап 11): только агрегаты и публичные поля (ник, счёт, роль, карта,
 * режим). uuid используется внутри для подсчёта уникальных и наружу не уходит.
 */
public final class PublicStatsRepository {
    private PublicStatsRepository() {}

    /** Итоги сервера: аккаунты, матчи, убийства, подъёмы, захваты, часы боя. */
    public static Map<String, Object> totals() throws SQLException {
        Map<String, Object> m = new LinkedHashMap<>();
        try (Connection c = DatabaseManager.getConnection();
                Statement s = c.createStatement()) {
            try (ResultSet rs = s.executeQuery("SELECT COUNT(*) FROM players")) {
                m.put("players", rs.next() ? rs.getLong(1) : 0);
            }
            try (ResultSet rs = s.executeQuery(matchCountSql())) {
                m.put("matches", rs.next() ? rs.getLong(1) : 0);
            }
            try (ResultSet rs = s.executeQuery("SELECT COALESCE(SUM(kills),0), COALESCE(SUM(revives),0),"
                    + " COALESCE(SUM(captures),0), COALESCE(SUM(playtime_seconds),0) FROM player_stats")) {
                if (rs.next()) {
                    m.put("kills", rs.getLong(1));
                    m.put("revives", rs.getLong(2));
                    m.put("captures", rs.getLong(3));
                    m.put("hours", rs.getLong(4) / 3600);
                }
            }
        }
        return m;
    }

    /** Условие «матч идёт в статистику» ({@link StatModes}): разминка и стрельбище — нет. */
    static String countedMode(String column) {
        return "COALESCE(" + column + ", '') NOT IN ('" + String.join("', '", StatModes.NO_STATS) + "')";
    }

    static String matchCountSql() {
        return "SELECT COUNT(*) FROM match_history WHERE " + countedMode("mode");
    }

    // Запросы с ключом match_history: имя колонки — MatchHistorySchema (match_id или старое id)
    static String recentMatchesSql(String idColumn) {
        return "SELECT " + idColumn + ", saved_at, ended_at, mode, map_name, winner, duration_seconds FROM match_history"
                + " WHERE (saved_at >= ? OR (saved_at = 0 AND ended_at >= ?)) AND " + countedMode("mode");
    }

    /** Ник участника для топов и рекордов: пустой у непроверенного — такие строки топ и рекорды пропускают. */
    static final String RANKED_NICK = "CASE WHEN " + PlayerRepository.RANKED + " THEN COALESCE(p.nickname, '') ELSE '' END";

    static String recentPlayersSql(String idColumn) {
        // ник — только проверенным (рекорды и топы, PlayerRepository.RANKED); счёт игроков и боёв — по всем
        return "SELECT mp.match_id, mp.uuid, mp.role, " + RANKED_NICK + ", mp.kills, mp.revives, mp.captures,"
                + " mp.score, mp.longest_kill, mp.deaths, mp.shots_fired, mp.shots_hit, mp.headshots FROM match_players mp"
                + " JOIN match_history mh ON mh." + idColumn + " = mp.match_id"
                + " LEFT JOIN players p ON p.uuid = mp.uuid"
                + " WHERE (mh.saved_at >= ? OR (mh.saved_at = 0 AND mh.ended_at >= ?)) AND " + countedMode("mh.mode");
    }

    static String roleCountsSql(String idColumn) {
        return "SELECT mp.role, COUNT(*) FROM match_players mp JOIN match_history mh ON mh." + idColumn
                + " = mp.match_id WHERE mp.uuid = ? AND mp.role <> '' AND " + countedMode("mh.mode")
                + " GROUP BY mp.role";
    }

    static String lastMatchesSql(String idColumn) {
        return "SELECT mh.map_name, mh.mode, mh.winner, mh.ended_at,"
                + " mh.duration_seconds, mp.team, mp.kills, mp.deaths, mp.assists, mp.score, mp.revives,"
                + " mp.captures, mp.role, mh." + idColumn + " FROM match_players mp JOIN match_history mh ON mh." + idColumn
                + " = mp.match_id WHERE mp.uuid = ? AND " + countedMode("mh.mode")
                + " ORDER BY mh." + idColumn + " DESC LIMIT ?";
    }

    /** Матчи примерно за {@code days} дней (с запасом сутки — день считает {@link PublicStats#dayOf}). */
    public static List<PublicStats.MatchRow> recentMatches(long sinceMs, String sinceDate) throws SQLException {
        List<PublicStats.MatchRow> out = new ArrayList<>();
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement(recentMatchesSql(MatchHistorySchema.id()))) {
            ps.setLong(1, sinceMs);
            ps.setString(2, sinceDate);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next())
                    out.add(new PublicStats.MatchRow(
                            rs.getLong(1),
                            rs.getLong(2),
                            rs.getString(3),
                            rs.getString(4),
                            rs.getString(5),
                            rs.getString(6),
                            rs.getInt(7)));
            }
        }
        return out;
    }

    /** Участники тех же матчей: uuid — только для счёта уникальных, ник и счётчики — для рекордов. */
    public static List<PublicStats.PlayerRow> recentPlayers(long sinceMs, String sinceDate) throws SQLException {
        List<PublicStats.PlayerRow> out = new ArrayList<>();
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement(recentPlayersSql(MatchHistorySchema.id()))) {
            ps.setLong(1, sinceMs);
            ps.setString(2, sinceDate);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next())
                    out.add(new PublicStats.PlayerRow(
                            rs.getLong(1),
                            rs.getString(2),
                            rs.getString(3),
                            rs.getString(4),
                            rs.getInt(5),
                            rs.getInt(6),
                            rs.getInt(7),
                            rs.getInt(8),
                            rs.getDouble(9),
                            rs.getInt(10),
                            rs.getInt(11),
                            rs.getInt(12),
                            rs.getInt(13)));
            }
        }
        return out;
    }

    /** Сколько раз игрок играл каждой ролью (для «любимой роли»). */
    public static Map<String, Integer> roleCounts(String uuid) throws SQLException {
        Map<String, Integer> out = new HashMap<>();
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement(roleCountsSql(MatchHistorySchema.id()))) {
            ps.setString(1, uuid);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) out.put(rs.getString(1), rs.getInt(2));
            }
        }
        return out;
    }

    /** Последние матчи игрока: карта, режим, победа, счёт, роль, когда (без uuid). */
    public static List<Map<String, Object>> lastMatches(String uuid, int limit) throws SQLException {
        List<Map<String, Object>> out = new ArrayList<>();
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement(lastMatchesSql(MatchHistorySchema.id()))) {
            ps.setString(1, uuid);
            ps.setInt(2, Math.max(1, Math.min(20, limit)));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("map", rs.getString(1));
                    m.put("mode", rs.getString(2));
                    String winner = rs.getString(3);
                    String team = rs.getString(6);
                    m.put("result", winner == null || "NONE".equalsIgnoreCase(winner)
                            ? "draw"
                            : winner.equalsIgnoreCase(team) ? "win" : "loss");
                    m.put("endedAt", rs.getString(4));
                    m.put("durationSeconds", rs.getInt(5));
                    m.put("kills", rs.getInt(7));
                    m.put("deaths", rs.getInt(8));
                    m.put("assists", rs.getInt(9));
                    m.put("score", rs.getInt(10));
                    m.put("revives", rs.getInt(11));
                    m.put("captures", rs.getInt(12));
                    m.put("role", rs.getString(13));
                    m.put("id", rs.getLong(14)); // страница матча #match/<id>
                    out.add(m);
                }
            }
        }
        return out;
    }

    /** Надетые титул и нашивка — названиями (картинки нашивок — текстуры игры, сайту не нужны). */
    public static Map<String, String> badges(String uuid) throws SQLException {
        Map<String, String> m = new LinkedHashMap<>();
        String sql = "SELECT st.name AS title_name, sp.name AS patch_name FROM players p "
                + PlayerRepository.BADGE_JOINS + "WHERE p.uuid = ?";
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, uuid);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    m.put("title", rs.getString(1) == null ? "" : rs.getString(1));
                    m.put("patch", rs.getString(2) == null ? "" : rs.getString(2));
                }
            }
        }
        return m;
    }
}
