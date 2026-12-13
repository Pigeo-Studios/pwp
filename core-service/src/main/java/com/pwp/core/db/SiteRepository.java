package com.pwp.core.db;

import com.pwp.core.api.SitePages;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Чтение для страниц сайта (матч, история, топ за период). Только матчи, что идут в статистику
 * ({@link PublicStatsRepository#countedMode}); наружу — ники, без uuid.
 */
public final class SiteRepository {
    private SiteRepository() {}

    static String leaderRowsSql(String idColumn, boolean period) {
        // в топ сайта — только проверенные: у остальных ник пустой, SitePages.leaders такие строки пропускает
        return "SELECT " + PublicStatsRepository.RANKED_NICK + ", mp.team, mh.winner, mp.kills, mp.deaths, mp.revives, mp.captures, mp.score"
                + " FROM match_players mp JOIN match_history mh ON mh." + idColumn + " = mp.match_id"
                + " LEFT JOIN players p ON p.uuid = mp.uuid WHERE " + PublicStatsRepository.countedMode("mh.mode")
                + (period ? " AND (mh.saved_at >= ? OR (mh.saved_at = 0 AND mh.ended_at >= ?))" : "");
    }

    static String matchSql(String idColumn) {
        return "SELECT map_name, mode, winner, team_blue_score, team_red_score, duration_seconds, ended_at, saved_at"
                + " FROM match_history WHERE " + idColumn + " = ? AND " + PublicStatsRepository.countedMode("mode");
    }

    static String matchPlayersSql() {
        return "SELECT COALESCE(p.nickname, ''), mp.team, mp.role, mp.kills, mp.deaths, mp.revives, mp.captures, mp.score"
                + " FROM match_players mp LEFT JOIN players p ON p.uuid = mp.uuid WHERE mp.match_id = ?";
    }

    static String recentSql(String idColumn) {
        return "SELECT mh." + idColumn + ", mh.map_name, mh.mode, mh.winner, mh.ended_at, mh.saved_at, mh.duration_seconds,"
                + " (SELECT COUNT(*) FROM match_players mp WHERE mp.match_id = mh." + idColumn + ")"
                + " FROM match_history mh WHERE " + PublicStatsRepository.countedMode("mh.mode")
                + " ORDER BY mh." + idColumn + " DESC LIMIT ?";
    }

    /** Участия за период ({@code sinceMs <= 0} — за всё время). */
    public static List<SitePages.LeaderRow> leaderRows(long sinceMs, String sinceDate) throws SQLException {
        boolean period = sinceMs > 0;
        List<SitePages.LeaderRow> out = new ArrayList<>();
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement(leaderRowsSql(MatchHistorySchema.id(), period))) {
            if (period) {
                ps.setLong(1, sinceMs);
                ps.setString(2, sinceDate);
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next())
                    out.add(new SitePages.LeaderRow(rs.getString(1), rs.getString(2), rs.getString(3), rs.getInt(4),
                            rs.getInt(5), rs.getInt(6), rs.getInt(7), rs.getInt(8)));
            }
        }
        return out;
    }

    /** Страница матча или null (нет такого или матч не идёт в статистику — разминка, стрельбище). */
    public static Map<String, Object> match(long id) throws SQLException {
        try (Connection c = DatabaseManager.getConnection()) {
            Map<String, Object> m = new LinkedHashMap<>();
            try (PreparedStatement ps = c.prepareStatement(matchSql(MatchHistorySchema.id()))) {
                ps.setLong(1, id);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) return null;
                    m.put("id", id);
                    m.put("map", rs.getString(1));
                    m.put("mode", rs.getString(2));
                    m.put("winner", rs.getString(3));
                    m.put("blueScore", rs.getInt(4));
                    m.put("redScore", rs.getInt(5));
                    m.put("durationSeconds", rs.getInt(6));
                    m.put("endedAt", rs.getString(7));
                    m.put("savedAt", rs.getLong(8));
                }
            }
            List<SitePages.MatchPlayerRow> players = new ArrayList<>();
            try (PreparedStatement ps = c.prepareStatement(matchPlayersSql())) {
                ps.setLong(1, id);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next())
                        players.add(new SitePages.MatchPlayerRow(rs.getString(1), rs.getString(2), rs.getString(3),
                                rs.getInt(4), rs.getInt(5), rs.getInt(6), rs.getInt(7), rs.getInt(8)));
                }
            }
            m.putAll(SitePages.matchTeams(players));
            return m;
        }
    }

    /** Последние матчи (для истории): id, карта, режим, победитель, когда, длительность, сколько бойцов. */
    public static List<Map<String, Object>> recent(int limit) throws SQLException {
        List<Map<String, Object>> out = new ArrayList<>();
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement(recentSql(MatchHistorySchema.id()))) {
            ps.setInt(1, Math.max(1, Math.min(50, limit)));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("id", rs.getLong(1));
                    m.put("map", rs.getString(2));
                    m.put("mode", rs.getString(3));
                    m.put("winner", rs.getString(4));
                    m.put("endedAt", rs.getString(5));
                    m.put("savedAt", rs.getLong(6));
                    m.put("durationSeconds", rs.getInt(7));
                    m.put("players", rs.getInt(8));
                    out.add(m);
                }
            }
        }
        return out;
    }
}
