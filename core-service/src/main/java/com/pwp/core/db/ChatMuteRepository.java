package com.pwp.core.db;

import com.pwp.api.moderation.ChatMute;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;

/** Муты чата (волна 3): метка «до» по uuid, 0 — навсегда ({@link ChatMute}). */
public final class ChatMuteRepository {
    private ChatMuteRepository() {}

    public static void set(String uuid, long until, String reason, String by, long now) throws SQLException {
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement("INSERT INTO chat_mutes (uuid, until_ms, reason, muted_by, created_at) "
                        + "VALUES (?, ?, ?, ?, ?) ON DUPLICATE KEY UPDATE until_ms = VALUES(until_ms), "
                        + "reason = VALUES(reason), muted_by = VALUES(muted_by), created_at = VALUES(created_at)")) {
            ps.setString(1, uuid);
            ps.setLong(2, until);
            ps.setString(3, reason == null ? "" : reason);
            ps.setString(4, by == null ? "" : by);
            ps.setLong(5, now);
            ps.executeUpdate();
        }
    }

    /** true — мут был. */
    public static boolean clear(String uuid) throws SQLException {
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement("DELETE FROM chat_mutes WHERE uuid = ?")) {
            ps.setString(1, uuid);
            return ps.executeUpdate() > 0;
        }
    }

    /** Действующие муты среди {@code uuids}: uuid → метка «до» (0 — навсегда). */
    public static Map<String, Long> active(Collection<String> uuids, long now) throws SQLException {
        Map<String, Long> out = new LinkedHashMap<>();
        if (uuids.isEmpty()) return out;
        String marks = String.join(",", java.util.Collections.nCopies(uuids.size(), "?"));
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement(
                        "SELECT uuid, until_ms FROM chat_mutes WHERE uuid IN (" + marks + ")")) {
            int i = 1;
            for (String u : uuids) ps.setString(i++, u);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    long until = rs.getLong(2);
                    if (ChatMute.active(until, now)) out.put(rs.getString(1), until);
                }
            }
        }
        return out;
    }
}
