package com.pwp.core.holiday;

import com.pwp.core.db.DatabaseManager;
import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Таблицы праздничных событий ({@code docs/HOLIDAY_EVENTS_PLAN.md} §4): запись события, кошелёк валюты игрока,
 * выданные предложения магазина дня, общая цель. Создаются {@code CREATE TABLE IF NOT EXISTS} при старте core
 * ({@link #TABLES}, тот же SQL — {@code core-service/sql/migration_add_holiday_events.sql}).
 */
public final class HolidayRepository {
    private HolidayRepository() {}

    public static final String[] TABLES = {
        "CREATE TABLE IF NOT EXISTS holiday_events ("
                + "event_id VARCHAR(32) PRIMARY KEY, "
                + "kind VARCHAR(16) NOT NULL, "
                + "enabled TINYINT NOT NULL DEFAULT 0, "
                + "config MEDIUMTEXT NOT NULL, "
                + "rev INT NOT NULL DEFAULT 1, "
                + "exchanged_at BIGINT NOT NULL DEFAULT 0, "
                + "created_at BIGINT NOT NULL DEFAULT 0, "
                + "updated_at BIGINT NOT NULL DEFAULT 0)",
        "CREATE TABLE IF NOT EXISTS player_event_currency ("
                + "uuid VARCHAR(36) NOT NULL, "
                + "event_id VARCHAR(32) NOT NULL, "
                + "balance BIGINT NOT NULL DEFAULT 0, "
                + "earned BIGINT NOT NULL DEFAULT 0, "
                + "spent BIGINT NOT NULL DEFAULT 0, "
                + "matches INT NOT NULL DEFAULT 0, "
                + "day_key DATE DEFAULT NULL, "
                + "day_earned INT NOT NULL DEFAULT 0, "
                + "exchanged_coins BIGINT NOT NULL DEFAULT 0, "
                + "updated_at BIGINT NOT NULL DEFAULT 0, "
                + "PRIMARY KEY (uuid, event_id), "
                + "INDEX idx_event_currency_event (event_id))",
        "CREATE TABLE IF NOT EXISTS player_event_offers ("
                + "uuid VARCHAR(36) NOT NULL, "
                + "event_id VARCHAR(32) NOT NULL, "
                + "day INT NOT NULL, "
                + "items VARCHAR(600) NOT NULL, "
                + "PRIMARY KEY (uuid, event_id, day))",
        "CREATE TABLE IF NOT EXISTS player_event_advent ("
                + "uuid VARCHAR(36) NOT NULL, "
                + "event_id VARCHAR(32) NOT NULL, "
                + "opened INT NOT NULL DEFAULT 0, "
                + "day_key DATE DEFAULT NULL, "
                + "day_opened INT NOT NULL DEFAULT 0, "
                + "PRIMARY KEY (uuid, event_id))",
        "CREATE TABLE IF NOT EXISTS holiday_goal ("
                + "event_id VARCHAR(32) PRIMARY KEY, "
                + "progress BIGINT NOT NULL DEFAULT 0, "
                + "announced_at BIGINT NOT NULL DEFAULT 0)"
    };

    /** Запись события. */
    public static final class EventRow {
        public String eventId;
        public String kind;
        public boolean enabled;
        public String config;
        public int rev;
        public long exchangedAt;
        public long updatedAt;
    }

    /** Кошелёк игрока в событии. */
    public static final class Wallet {
        public long balance;
        public long earned;
        public long spent;
        public int matches;
        public LocalDate dayKey;
        public int dayEarned;
        public long exchangedCoins;

        public int earnedOn(LocalDate day) {
            return day.equals(dayKey) ? dayEarned : 0;
        }
    }

    // ===== события =====

    public static List<EventRow> all() throws SQLException {
        List<EventRow> out = new ArrayList<>();
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement(
                        "SELECT event_id, kind, enabled, config, rev, exchanged_at, updated_at FROM holiday_events "
                                + "ORDER BY event_id");
                ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                EventRow r = new EventRow();
                r.eventId = rs.getString(1);
                r.kind = rs.getString(2);
                r.enabled = rs.getBoolean(3);
                r.config = rs.getString(4);
                r.rev = rs.getInt(5);
                r.exchangedAt = rs.getLong(6);
                r.updatedAt = rs.getLong(7);
                out.add(r);
            }
        }
        return out;
    }

    /** Создать запись, если её нет (заготовка по умолчанию; правки владельца не перетирает). */
    public static boolean insertIfAbsent(String eventId, String kind, String config, long now) throws SQLException {
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement(
                        "INSERT IGNORE INTO holiday_events (event_id, kind, enabled, config, rev, created_at, updated_at) "
                                + "VALUES (?, ?, 0, ?, 1, ?, ?)")) {
            ps.setString(1, eventId);
            ps.setString(2, kind);
            ps.setString(3, config);
            ps.setLong(4, now);
            ps.setLong(5, now);
            return ps.executeUpdate() > 0;
        }
    }

    /** Сохранить запись (из пульта): {@code rev} растёт. */
    public static void upsert(String eventId, String kind, boolean enabled, String config, long now) throws SQLException {
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement(
                        "INSERT INTO holiday_events (event_id, kind, enabled, config, rev, created_at, updated_at) "
                                + "VALUES (?, ?, ?, ?, 1, ?, ?) ON DUPLICATE KEY UPDATE kind = VALUES(kind), "
                                + "enabled = VALUES(enabled), config = VALUES(config), rev = rev + 1, "
                                + "updated_at = VALUES(updated_at)")) {
            ps.setString(1, eventId);
            ps.setString(2, kind);
            ps.setBoolean(3, enabled);
            ps.setString(4, config);
            ps.setLong(5, now);
            ps.setLong(6, now);
            ps.executeUpdate();
        }
    }

    public static boolean setEnabled(String eventId, boolean enabled, long now) throws SQLException {
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement(
                        "UPDATE holiday_events SET enabled = ?, rev = rev + 1, updated_at = ? WHERE event_id = ?")) {
            ps.setBoolean(1, enabled);
            ps.setLong(2, now);
            ps.setString(3, eventId);
            return ps.executeUpdate() > 0;
        }
    }

    /** Отметить обмен остатка (один раз): false — уже обменяно другим потоком. */
    public static boolean markExchanged(String eventId, long now) throws SQLException {
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement(
                        "UPDATE holiday_events SET exchanged_at = ? WHERE event_id = ? AND exchanged_at = 0")) {
            ps.setLong(1, now);
            ps.setString(2, eventId);
            return ps.executeUpdate() > 0;
        }
    }

    // ===== «12 дней фронта» =====

    public static com.pwp.api.holiday.AdventCalendar.State advent(String uuid, String eventId) throws SQLException {
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement(
                        "SELECT opened, day_key, day_opened FROM player_event_advent WHERE uuid = ? AND event_id = ?")) {
            ps.setString(1, uuid);
            ps.setString(2, eventId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return com.pwp.api.holiday.AdventCalendar.State.EMPTY;
                Date d = rs.getDate(2);
                return new com.pwp.api.holiday.AdventCalendar.State(
                        rs.getInt(1), d == null ? null : d.toLocalDate(), rs.getInt(3));
            }
        }
    }

    /** Открыть ячейку: условно по прежнему числу открытых (повтор записи матча второй ячейки не даст). */
    public static boolean openAdvent(String uuid, String eventId, int openedBefore, LocalDate day, int dayOpened)
            throws SQLException {
        try (Connection c = DatabaseManager.getConnection()) {
            if (openedBefore == 0) {
                try (PreparedStatement ps = c.prepareStatement(
                        "INSERT IGNORE INTO player_event_advent (uuid, event_id, opened, day_key, day_opened) "
                                + "VALUES (?, ?, 1, ?, ?)")) {
                    ps.setString(1, uuid);
                    ps.setString(2, eventId);
                    ps.setDate(3, Date.valueOf(day));
                    ps.setInt(4, dayOpened);
                    if (ps.executeUpdate() > 0) return true;
                }
            }
            try (PreparedStatement ps = c.prepareStatement(
                    "UPDATE player_event_advent SET opened = opened + 1, day_key = ?, day_opened = ? "
                            + "WHERE uuid = ? AND event_id = ? AND opened = ?")) {
                ps.setDate(1, Date.valueOf(day));
                ps.setInt(2, dayOpened);
                ps.setString(3, uuid);
                ps.setString(4, eventId);
                ps.setInt(5, openedBefore);
                return ps.executeUpdate() > 0;
            }
        }
    }

    // ===== кошелёк =====

    public static Wallet wallet(String uuid, String eventId) throws SQLException {
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement(
                        "SELECT balance, earned, spent, matches, day_key, day_earned, exchanged_coins "
                                + "FROM player_event_currency WHERE uuid = ? AND event_id = ?")) {
            ps.setString(1, uuid);
            ps.setString(2, eventId);
            try (ResultSet rs = ps.executeQuery()) {
                Wallet w = new Wallet();
                if (rs.next()) {
                    w.balance = rs.getLong(1);
                    w.earned = rs.getLong(2);
                    w.spent = rs.getLong(3);
                    w.matches = rs.getInt(4);
                    Date d = rs.getDate(5);
                    w.dayKey = d == null ? null : d.toLocalDate();
                    w.dayEarned = rs.getInt(6);
                    w.exchangedCoins = rs.getLong(7);
                }
                return w;
            }
        }
    }

    /**
     * Начислить за матч: {@code gain} в баланс и заработанное, +1 матч, дневной счётчик ({@code dayEarned} — уже с
     * учётом начисления, на день {@code day}).
     */
    public static void addMatch(String uuid, String eventId, int gain, LocalDate day, int dayEarned, long now)
            throws SQLException {
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement(
                        "INSERT INTO player_event_currency (uuid, event_id, balance, earned, matches, day_key, day_earned, "
                                + "updated_at) VALUES (?, ?, ?, ?, 1, ?, ?, ?) ON DUPLICATE KEY UPDATE "
                                + "balance = balance + VALUES(balance), earned = earned + VALUES(earned), "
                                + "matches = matches + 1, day_key = VALUES(day_key), day_earned = VALUES(day_earned), "
                                + "updated_at = VALUES(updated_at)")) {
            ps.setString(1, uuid);
            ps.setString(2, eventId);
            ps.setLong(3, gain);
            ps.setLong(4, gain);
            ps.setDate(5, Date.valueOf(day));
            ps.setInt(6, dayEarned);
            ps.setLong(7, now);
            ps.executeUpdate();
        }
    }

    /** Награда валютой (задание, дорожка): в баланс и в заработанное, без дневного потолка. */
    public static void addBonus(String uuid, String eventId, long amount, long now) throws SQLException {
        if (amount <= 0) return;
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement(
                        "INSERT INTO player_event_currency (uuid, event_id, balance, earned, updated_at) VALUES (?, ?, ?, ?, ?) "
                                + "ON DUPLICATE KEY UPDATE balance = balance + VALUES(balance), "
                                + "earned = earned + VALUES(earned), updated_at = VALUES(updated_at)")) {
            ps.setString(1, uuid);
            ps.setString(2, eventId);
            ps.setLong(3, amount);
            ps.setLong(4, amount);
            ps.setLong(5, now);
            ps.executeUpdate();
        }
    }

    /** Условное списание: false — не хватает. */
    public static boolean spend(String uuid, String eventId, long amount, long now) throws SQLException {
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement(
                        "UPDATE player_event_currency SET balance = balance - ?, spent = spent + ?, updated_at = ? "
                                + "WHERE uuid = ? AND event_id = ? AND balance >= ?")) {
            ps.setLong(1, amount);
            ps.setLong(2, amount);
            ps.setLong(3, now);
            ps.setString(4, uuid);
            ps.setString(5, eventId);
            ps.setLong(6, amount);
            return ps.executeUpdate() > 0;
        }
    }

    /** Вернуть списанное (выдача вещи не удалась). */
    public static void refund(String uuid, String eventId, long amount, long now) throws SQLException {
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement(
                        "UPDATE player_event_currency SET balance = balance + ?, spent = spent - ?, updated_at = ? "
                                + "WHERE uuid = ? AND event_id = ?")) {
            ps.setLong(1, amount);
            ps.setLong(2, amount);
            ps.setLong(3, now);
            ps.setString(4, uuid);
            ps.setString(5, eventId);
            ps.executeUpdate();
        }
    }

    /** Участники события (сыграли хотя бы один матч). */
    public static List<String> participants(String eventId) throws SQLException {
        List<String> out = new ArrayList<>();
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement(
                        "SELECT uuid FROM player_event_currency WHERE event_id = ? AND matches > 0")) {
            ps.setString(1, eventId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) out.add(rs.getString(1));
            }
        }
        return out;
    }

    /** Ненулевые остатки события: uuid → баланс. */
    public static Map<String, Long> leftovers(String eventId) throws SQLException {
        Map<String, Long> out = new LinkedHashMap<>();
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement(
                        "SELECT uuid, balance FROM player_event_currency WHERE event_id = ? AND balance > 0")) {
            ps.setString(1, eventId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) out.put(rs.getString(1), rs.getLong(2));
            }
        }
        return out;
    }

    /** Обнулить остаток и запомнить, сколько Coins за него дано (только если баланс не изменился). */
    public static boolean exchange(String uuid, String eventId, long balance, long coins, long now) throws SQLException {
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement(
                        "UPDATE player_event_currency SET balance = 0, spent = spent + ?, exchanged_coins = ?, "
                                + "updated_at = ? WHERE uuid = ? AND event_id = ? AND balance = ?")) {
            ps.setLong(1, balance);
            ps.setLong(2, coins);
            ps.setLong(3, now);
            ps.setString(4, uuid);
            ps.setString(5, eventId);
            ps.setLong(6, balance);
            return ps.executeUpdate() > 0;
        }
    }

    // ===== магазин дня =====

    /** Выданные игроку предложения: день события → id вещей. */
    public static Map<Integer, List<String>> offers(String uuid, String eventId) throws SQLException {
        Map<Integer, List<String>> out = new LinkedHashMap<>();
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement(
                        "SELECT day, items FROM player_event_offers WHERE uuid = ? AND event_id = ? ORDER BY day")) {
            ps.setString(1, uuid);
            ps.setString(2, eventId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String items = rs.getString(2);
                    out.put(rs.getInt(1), items == null || items.isEmpty() ? List.of() : Arrays.asList(items.split(",")));
                }
            }
        }
        return out;
    }

    /** Запомнить предложения дня (первый запрос дня; повтор — без изменений). */
    public static void saveOffers(String uuid, String eventId, int day, List<String> items) throws SQLException {
        String joined = String.join(",", items);
        if (joined.length() > 600) joined = joined.substring(0, 600);
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement(
                        "INSERT IGNORE INTO player_event_offers (uuid, event_id, day, items) VALUES (?, ?, ?, ?)")) {
            ps.setString(1, uuid);
            ps.setString(2, eventId);
            ps.setInt(3, day);
            ps.setString(4, joined);
            ps.executeUpdate();
        }
    }

    // ===== общая цель =====

    /** Прибавить к цели; вернуть {@code [до, после, announcedAt]}. */
    public static synchronized long[] addGoal(String eventId, long delta) throws SQLException {
        long before = goal(eventId)[0];
        if (delta > 0) {
            try (Connection c = DatabaseManager.getConnection();
                    PreparedStatement ps = c.prepareStatement(
                            "INSERT INTO holiday_goal (event_id, progress) VALUES (?, ?) "
                                    + "ON DUPLICATE KEY UPDATE progress = progress + VALUES(progress)")) {
                ps.setString(1, eventId);
                ps.setLong(2, delta);
                ps.executeUpdate();
            }
        }
        long[] g = goal(eventId);
        return new long[] {before, g[0], g[1]};
    }

    /** {@code [progress, announcedAt]}. */
    public static long[] goal(String eventId) throws SQLException {
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement(
                        "SELECT progress, announced_at FROM holiday_goal WHERE event_id = ?")) {
            ps.setString(1, eventId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? new long[] {rs.getLong(1), rs.getLong(2)} : new long[] {0, 0};
            }
        }
    }

    public static void setAnnounced(String eventId, long now) throws SQLException {
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement("UPDATE holiday_goal SET announced_at = ? WHERE event_id = ?")) {
            ps.setLong(1, now);
            ps.setString(2, eventId);
            ps.executeUpdate();
        }
    }
}
