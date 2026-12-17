package com.pwp.core.db;

import com.pwp.core.api.Idempotency;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/**
 * Хранилище ответов по Idempotency-Key (таблица {@code api_idempotency}, срок — {@link Idempotency#KEEP_MS}). Резерв —
 * строка со {@code status = 0} и пустым телом: таблица та же, новых колонок нет (старые строки — готовые ответы 200).
 */
public final class IdempotencyRepository implements Idempotency.Store {
    private static volatile long lastCleanup;

    @Override
    public Idempotency.Saved find(String key) throws SQLException {
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement("SELECT status, body FROM api_idempotency WHERE idem_key = ?")) {
            ps.setString(1, key);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? new Idempotency.Saved(rs.getInt(1), rs.getString(2)) : null;
            }
        }
    }

    @Override
    public boolean reserve(String key, long now) throws SQLException {
        try (Connection c = DatabaseManager.getConnection()) {
            if (now - lastCleanup > 3_600_000L) { // раз в час — старые ключи вон
                lastCleanup = now;
                try (PreparedStatement del = c.prepareStatement("DELETE FROM api_idempotency WHERE created_at < ?")) {
                    del.setLong(1, now - Idempotency.KEEP_MS);
                    del.executeUpdate();
                }
            }
            // PRIMARY KEY idem_key: из двух одновременных INSERT строку вставит только один
            try (PreparedStatement ps = c.prepareStatement(
                    "INSERT IGNORE INTO api_idempotency (idem_key, status, body, created_at) VALUES (?, ?, '', ?)")) {
                ps.setString(1, key);
                ps.setInt(2, Idempotency.PENDING);
                ps.setLong(3, now);
                return ps.executeUpdate() == 1;
            }
        }
    }

    @Override
    public boolean takeOver(String key, long now, long staleBefore) throws SQLException {
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement(
                        "UPDATE api_idempotency SET created_at = ? WHERE idem_key = ? AND status = ? AND created_at < ?")) {
            ps.setLong(1, now);
            ps.setString(2, key);
            ps.setInt(3, Idempotency.PENDING);
            ps.setLong(4, staleBefore);
            return ps.executeUpdate() == 1;
        }
    }

    @Override
    public void save(String key, int status, String body, long now) throws SQLException {
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement(
                        "INSERT INTO api_idempotency (idem_key, status, body, created_at) VALUES (?, ?, ?, ?) "
                                + "ON DUPLICATE KEY UPDATE status = VALUES(status), body = VALUES(body), "
                                + "created_at = VALUES(created_at)")) {
            ps.setString(1, key);
            ps.setInt(2, status);
            ps.setString(3, body);
            ps.setLong(4, now);
            ps.executeUpdate();
        }
    }

    @Override
    public void release(String key) throws SQLException {
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement(
                        "DELETE FROM api_idempotency WHERE idem_key = ? AND status = ?")) {
            ps.setString(1, key);
            ps.setInt(2, Idempotency.PENDING);
            ps.executeUpdate();
        }
    }
}
