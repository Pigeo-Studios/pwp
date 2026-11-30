package com.pwp.core.db;

import com.pwp.api.progress.FounderAward;
import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Этапы 6–7 беты: прогресс заданий недели, награда «Основатель», «Баг или идея», события воронки, данные для D1/D7.
 * Таблицы создаёт {@link DatabaseManager} ({@code CREATE TABLE IF NOT EXISTS}, то же —
 * {@code sql/migration_add_progress_feedback_funnel.sql}).
 */
public final class ProgressRepository {
    private ProgressRepository() {}

    // ===================================================== задания недели

    /** Прогресс игрока за неделю: id задания → прогресс. */
    public static Map<String, Integer> questProgress(String uuid, LocalDate weekStart) throws SQLException {
        Map<String, Integer> out = new HashMap<>();
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement(
                        "SELECT quest_id, progress FROM weekly_quest_progress WHERE uuid = ? AND week_start = ?")) {
            ps.setString(1, uuid);
            ps.setDate(2, Date.valueOf(weekStart));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) out.put(rs.getString(1), rs.getInt(2));
            }
        }
        return out;
    }

    /** Записать прогресс задания; {@code completedAt} > 0 ставится один раз (первое выполнение). */
    public static void saveQuest(
            String uuid, LocalDate weekStart, String questId, int progress, int target, long completedAt, long now)
            throws SQLException {
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement(
                        "INSERT INTO weekly_quest_progress (uuid, week_start, quest_id, progress, target, completed_at,"
                                + " updated_at) VALUES (?, ?, ?, ?, ?, ?, ?) ON DUPLICATE KEY UPDATE"
                                + " progress = VALUES(progress), target = VALUES(target),"
                                + " completed_at = IF(completed_at = 0, VALUES(completed_at), completed_at),"
                                + " updated_at = VALUES(updated_at)")) {
            ps.setString(1, uuid);
            ps.setDate(2, Date.valueOf(weekStart));
            ps.setString(3, questId);
            ps.setInt(4, progress);
            ps.setInt(5, target);
            ps.setLong(6, completedAt);
            ps.setLong(7, now);
            ps.executeUpdate();
        }
    }

    // ===================================================== «Основатель»

    public static boolean hasItem(String uuid, String skinId) throws SQLException {
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement(
                        "SELECT 1 FROM player_cosmetics WHERE player_uuid = ? AND skin_id = ? LIMIT 1")) {
            ps.setString(1, uuid);
            ps.setString(2, skinId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    /** Титул «Основатель» ({@link FounderAward}): не передаётся и не удаляется; true — выдан сейчас. */
    public static boolean grantFounder(String uuid) throws SQLException {
        if (hasItem(uuid, FounderAward.ITEM_ID)) return false;
        PlayerRepository.ensurePlayerExists(uuid);
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement(
                        "INSERT INTO player_cosmetics (item_uuid, player_uuid, skin_id, slot_type, rarity, source,"
                                + " tradeable, deletable) VALUES (?, ?, ?, ?, ?, ?, FALSE, FALSE)")) {
            ps.setString(1, UUID.randomUUID().toString());
            ps.setString(2, uuid);
            ps.setString(3, FounderAward.ITEM_ID);
            ps.setString(4, FounderAward.SLOT);
            ps.setString(5, FounderAward.RARITY);
            ps.setString(6, FounderAward.SOURCE);
            ps.executeUpdate();
        }
        return true;
    }

    // ===================================================== «Баг или идея»

    public static final class Feedback {
        public long id;
        public String kind = "", uuid = "", name = "", server = "", map = "", mode = "", pos = "", versions = "";
        public String text = "", log = "", status = "open";
        public long createdAt, closedAt;
    }

    public static long addFeedback(Feedback f) throws SQLException {
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement(
                        "INSERT INTO player_feedback (kind, uuid, name, server, map_name, mode, pos, versions, text,"
                                + " log_tail, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                        java.sql.Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, f.kind);
            ps.setString(2, f.uuid);
            ps.setString(3, f.name);
            ps.setString(4, f.server);
            ps.setString(5, f.map);
            ps.setString(6, f.mode);
            ps.setString(7, f.pos);
            ps.setString(8, f.versions);
            ps.setString(9, f.text);
            ps.setString(10, f.log);
            ps.setLong(11, f.createdAt);
            ps.executeUpdate();
            try (ResultSet k = ps.getGeneratedKeys()) {
                return k.next() ? k.getLong(1) : 0;
            }
        }
    }

    /** Время сообщений игрока не раньше {@code since} — для лимита частоты ({@code FeedbackLimits}). */
    public static List<Long> feedbackTimes(String uuid, long since) throws SQLException {
        List<Long> out = new ArrayList<>();
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement(
                        "SELECT created_at FROM player_feedback WHERE uuid = ? AND created_at > ?")) {
            ps.setString(1, uuid);
            ps.setLong(2, since);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) out.add(rs.getLong(1));
            }
        }
        return out;
    }

    /** Список (новые id больше {@code after}, по возрастанию id); {@code status} null — все; лог не читается. */
    public static List<Feedback> feedback(String status, long after, int limit) throws SQLException {
        String sql = "SELECT id, kind, uuid, name, server, map_name, mode, pos, versions, text, status, created_at,"
                + " closed_at, CHAR_LENGTH(log_tail) AS log_len FROM player_feedback WHERE id > ?"
                + (status == null ? "" : " AND status = ?")
                + " ORDER BY id ASC LIMIT ?";
        List<Feedback> out = new ArrayList<>();
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement(sql)) {
            int i = 1;
            ps.setLong(i++, after);
            if (status != null) ps.setString(i++, status);
            ps.setInt(i, limit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Feedback f = read(rs);
                    f.log = rs.getInt("log_len") > 0 ? null : "";
                    out.add(f);
                }
            }
        }
        return out;
    }

    public static Feedback feedbackById(long id) throws SQLException {
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement(
                        "SELECT id, kind, uuid, name, server, map_name, mode, pos, versions, text, status, created_at,"
                                + " closed_at, log_tail FROM player_feedback WHERE id = ?")) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return null;
                Feedback f = read(rs);
                String log = rs.getString("log_tail");
                f.log = log == null ? "" : log;
                return f;
            }
        }
    }

    public static boolean closeFeedback(long id, long now) throws SQLException {
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement(
                        "UPDATE player_feedback SET status = 'closed', closed_at = ? WHERE id = ? AND status = 'open'")) {
            ps.setLong(1, now);
            ps.setLong(2, id);
            return ps.executeUpdate() > 0;
        }
    }

    private static Feedback read(ResultSet rs) throws SQLException {
        Feedback f = new Feedback();
        f.id = rs.getLong("id");
        f.kind = rs.getString("kind");
        f.uuid = rs.getString("uuid");
        f.name = rs.getString("name");
        f.server = rs.getString("server");
        f.map = rs.getString("map_name");
        f.mode = rs.getString("mode");
        f.pos = rs.getString("pos");
        f.versions = rs.getString("versions");
        f.text = rs.getString("text");
        f.status = rs.getString("status");
        f.createdAt = rs.getLong("created_at");
        f.closedAt = rs.getLong("closed_at");
        return f;
    }

    // ===================================================== воронка

    public record FunnelEvent(String uuid, String step, String server, long at) {}

    public static int addFunnelEvents(List<FunnelEvent> events) throws SQLException {
        if (events.isEmpty()) return 0;
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement(
                        "INSERT INTO funnel_events (uuid, step, server, created_at) VALUES (?, ?, ?, ?)")) {
            for (FunnelEvent e : events) {
                ps.setString(1, e.uuid());
                ps.setString(2, e.step());
                ps.setString(3, e.server());
                ps.setLong(4, e.at());
                ps.addBatch();
            }
            int n = 0;
            for (int r : ps.executeBatch()) n += Math.max(0, r);
            return n;
        }
    }

    /** Шаги каждого игрока за период {@code [from, to)} (epoch ms): uuid → набор id шагов. */
    public static Map<String, java.util.Set<String>> funnelSteps(long from, long to) throws SQLException {
        Map<String, java.util.Set<String>> out = new LinkedHashMap<>();
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement(
                        "SELECT DISTINCT uuid, step FROM funnel_events WHERE created_at >= ? AND created_at < ?")) {
            ps.setLong(1, from);
            ps.setLong(2, to);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.computeIfAbsent(rs.getString(1), k -> new java.util.HashSet<>())
                            .add(rs.getString(2));
                }
            }
        }
        return out;
    }

    // ===================================================== D1/D7

    /** Первый заход игроков, зашедших не раньше {@code fromEpochSec}: uuid → epoch-секунды. */
    public static Map<String, Long> firstJoins(long fromEpochSec) throws SQLException {
        Map<String, Long> out = new HashMap<>();
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement(
                        "SELECT uuid, UNIX_TIMESTAMP(first_join) FROM players WHERE first_join >= FROM_UNIXTIME(?)")) {
            ps.setLong(1, fromEpochSec);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) out.put(rs.getString(1), rs.getLong(2));
            }
        }
        return out;
    }

    /** Строка «игрок сыграл матч»: время сохранения в core (ms, 0 — старый матч) и строка конца матча с сервера. */
    public record PlayedMatch(String uuid, long savedAt, String endedAt) {}

    /** Сыгранные матчи игроков, впервые зашедших не раньше {@code fromEpochSec} (один запрос). */
    public static List<PlayedMatch> playedMatches(long fromEpochSec) throws SQLException {
        List<PlayedMatch> out = new ArrayList<>();
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement(playedMatchesSql(MatchHistorySchema.id()))) {
            ps.setLong(1, fromEpochSec);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) out.add(new PlayedMatch(rs.getString(1), rs.getLong(2), rs.getString(3)));
            }
        }
        return out;
    }

    /** Запрос {@link #playedMatches}: ключ {@code match_history} — {@code idColumn} ({@link MatchHistorySchema}). */
    static String playedMatchesSql(String idColumn) {
        return "SELECT mp.uuid, mh.saved_at, mh.ended_at FROM match_players mp"
                + " JOIN match_history mh ON mh." + idColumn + " = mp.match_id"
                + " JOIN players p ON p.uuid = mp.uuid WHERE p.first_join >= FROM_UNIXTIME(?)";
    }

    /** Запрос {@link #markMatchSaved}. */
    static String markSavedSql(String idColumn) {
        return "UPDATE match_history SET saved_at = ? WHERE " + idColumn + " = ?";
    }

    /** Время сохранения матча в core (для D1/D7: строка {@code ended_at} — время сервера матча). */
    public static void markMatchSaved(long matchId, long now) throws SQLException {
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement(markSavedSql(MatchHistorySchema.id()))) {
            ps.setLong(1, now);
            ps.setLong(2, matchId);
            ps.executeUpdate();
        }
    }
}
