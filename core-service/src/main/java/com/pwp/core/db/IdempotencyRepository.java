package com.pwp.core.db;

import com.pwp.core.api.Idempotency;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/** Хранилище ответов по Idempotency-Key (таблица {@code api_idempotency}, срок — {@link Idempotency#KEEP_MS}). */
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
    public void save(String key, int status, String body, long now) throws SQLException {
        try (Connection c = DatabaseManager.getConnection()) {
            try (PreparedStatement ps = c.prepareStatement(
                    "INSERT IGNORE INTO api_idempotency (idem_key, status, body, created_at) VALUES (?, ?, ?, ?)")) {
                ps.setString(1, key);
                ps.setInt(2, status);
                ps.setString(3, body);
                ps.setLong(4, now);
                ps.executeUpdate();
            }
            if (now - lastCleanup > 3_600_000L) { // раз в час — старые ключи вон
                lastCleanup = now;
                try (PreparedStatement del = c.prepareStatement("DELETE FROM api_idempotency WHERE created_at < ?")) {
                    del.setLong(1, now - Idempotency.KEEP_MS);
                    del.executeUpdate();
                }
            }
        }
    }
}
