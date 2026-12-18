package com.pwp.core.db;

import com.pwp.core.model.MatchPlayer;
import com.pwp.core.model.MatchResult;

import java.sql.*;

public class MatchRepository {

    /** Ключ повтора: тот же набор знаков и длина, что у {@code Idempotency-Key}; иное — ключа нет. */
    private static final java.util.regex.Pattern KEY = java.util.regex.Pattern.compile("[A-Za-z0-9._:-]{8,120}");

    /** Итог записи: {@code duplicate} — матч с этим ключом уже записан, ничего не добавлено (начислять нельзя). */
    public record Saved(long matchId, boolean duplicate) {}

    /** Ключ матча: из тела ({@code matchKey}), иначе заголовок {@code Idempotency-Key}; мусор и пусто — null. */
    public static String matchKey(String bodyKey, String header) {
        for (String k : new String[] {bodyKey, header}) {
            if (k != null && KEY.matcher(k.trim()).matches()) return k.trim();
        }
        return null;
    }

    static String insertSql(boolean withKey) {
        return "INSERT INTO match_history (map_name, mode, team_blue_score, team_red_score, "
                + "winner, duration_seconds, started_at, ended_at" + (withKey ? ", " + MatchHistorySchema.MATCH_KEY : "")
                + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?" + (withKey ? ", ?" : "") + ")";
    }

    static String findByKeySql(String id) {
        return "SELECT " + id + " FROM match_history WHERE " + MatchHistorySchema.MATCH_KEY + " = ?";
    }

    /** Без ключа — как раньше: каждый вызов — новая запись. */
    public static long saveMatch(MatchResult match) throws SQLException {
        return saveMatch(match, null).matchId();
    }

    /**
     * Запись матча и игроков одной транзакцией. С ключом (и колонкой {@code match_key} в БД) — не больше одной
     * записи на ключ: уже есть — {@code duplicate} и прежний id; два одновременных запроса развязывает UNIQUE-индекс
     * (второй получает «дубль» и читает запись первого).
     */
    public static Saved saveMatch(MatchResult match, String key) throws SQLException {
        String k = MatchHistorySchema.hasMatchKey() ? key : null;
        if (k != null) {
            Long prev = findByKey(k);
            if (prev != null) return new Saved(prev, true);
        }
        try {
            return new Saved(insert(match, k), false);
        } catch (SQLIntegrityConstraintViolationException e) {
            // дубль ключа (1062): параллельный запрос записал первым; иное нарушение — ошибка как была
            Long prev = k == null || e.getErrorCode() != 1062 ? null : findByKey(k);
            if (prev == null) throw e;
            return new Saved(prev, true);
        }
    }

    private static Long findByKey(String key) throws SQLException {
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement(findByKeySql(MatchHistorySchema.id()))) {
            ps.setString(1, key);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : null;
            }
        }
    }

    private static long insert(MatchResult match, String key) throws SQLException {
        Connection c = DatabaseManager.getConnection();
        // setAutoCommit — внутри try: если он бросит, finally всё равно вернёт соединение в пул
        try {
            c.setAutoCommit(false);
            PreparedStatement ps = c.prepareStatement(insertSql(key != null), Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, match.mapName);
            ps.setString(2, match.mode);
            ps.setInt(3, match.teamBlueScore);
            ps.setInt(4, match.teamRedScore);
            ps.setString(5, match.winner);
            ps.setInt(6, match.durationSeconds);
            ps.setString(7, match.startedAt);
            ps.setString(8, match.endedAt);
            if (key != null) ps.setString(9, key);
            ps.executeUpdate();

            ResultSet keys = ps.getGeneratedKeys();
            keys.next();
            long matchId = keys.getLong(1);
            keys.close();
            ps.close();

            if (match.players != null) {
                // базовые колонки, затем счётчики MatchPlayerColumns.MATCH (у старого мода — нули)
                ps = c.prepareStatement(MatchPlayerColumns.insertSql());
                for (MatchPlayer mp : match.players) {
                    ps.setLong(1, matchId);
                    ps.setString(2, mp.uuid);
                    ps.setString(3, mp.team);
                    ps.setInt(4, mp.kills);
                    ps.setInt(5, mp.deaths);
                    ps.setInt(6, mp.assists);
                    ps.setInt(7, mp.score);
                    ps.setInt(8, mp.vehicleKills);
                    ps.setInt(9, mp.captures);
                    ps.setInt(10, mp.revives);
                    ps.setInt(11, mp.shotsFired);
                    ps.setInt(12, mp.shotsHit);
                    ps.setDouble(13, mp.damageDealt);
                    ps.setDouble(14, mp.healingDone);
                    ps.setInt(15, mp.suppliesDelivered);
                    ps.setDouble(16, mp.longestKill);
                    ps.setString(17, mp.role != null ? mp.role : "");
                    ps.setInt(18, mp.squadId);
                    ps.setBoolean(19, mp.wasSquadLeader);
                    ps.setInt(20, mp.vehiclesDestroyed);
                    ps.setInt(21, mp.airVehiclesDestroyed);
                    ps.setInt(22, mp.headshots);
                    int i = MatchPlayerColumns.BASE.size() + 1;
                    for (MatchPlayerColumns.Col<MatchPlayer> col : MatchPlayerColumns.MATCH) ps.setLong(i++, col.of(mp));
                    ps.addBatch();
                }
                ps.executeBatch();
            }

            c.commit();
            return matchId;
        } catch (SQLException e) {
            // ошибка отката не затирает исходную, а close() ниже вызывается всегда — иначе слот пула терялся
            DatabaseManager.rollbackQuietly(c, e);
            throw e;
        } finally {
            DatabaseManager.closeTx(c);
        }
    }

    public static MatchResult getLastMatch() throws SQLException {
        Connection c = DatabaseManager.getConnection();
        try {
            PreparedStatement ps = c.prepareStatement(
                    "SELECT map_name, mode, team_blue_score, team_red_score, " +
                    "winner, duration_seconds, started_at, ended_at " +
                    "FROM match_history WHERE " + PublicStatsRepository.countedMode("mode") +
                    " ORDER BY ended_at DESC LIMIT 1");
            ResultSet rs = ps.executeQuery();
            if (!rs.next()) return null;
            MatchResult m = new MatchResult();
            m.mapName = rs.getString("map_name");
            m.mode = rs.getString("mode");
            m.teamBlueScore = rs.getInt("team_blue_score");
            m.teamRedScore = rs.getInt("team_red_score");
            m.winner = rs.getString("winner");
            m.durationSeconds = rs.getInt("duration_seconds");
            m.startedAt = rs.getString("started_at");
            m.endedAt = rs.getString("ended_at");
            rs.close();
            ps.close();
            return m;
        } finally {
            c.close();
        }
    }
}
