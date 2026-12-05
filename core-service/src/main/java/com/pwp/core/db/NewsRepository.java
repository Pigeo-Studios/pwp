package com.pwp.core.db;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Таблица {@code news} (этап 17b): лента новостей для сайта, лаунчера и игры. */
public final class NewsRepository {
    /**
     * {@code notifyTg}/{@code notifyDiscord} — разослать ли ботами (bots/news_feed.py) в Telegram и Discord.
     * {@code startsAt} — начало ивента (мс, только у тега event): лаунчер предложит «Напомнить за 15 мин»;
     * 0 — нет; {@link #KEEP} — при правке не менять (старые формы поле не шлют).
     */
    public record News(
            String title,
            String body,
            String tag,
            String imageUrl,
            boolean pinned,
            boolean published,
            boolean notifyTg,
            boolean notifyDiscord,
            long startsAt) {}

    /** {@code startsAt} не прислан — оставить прежний. */
    public static final long KEEP = -1;

    private NewsRepository() {}

    /** Новые первыми, закреплённые — выше всех; {@code all} — и скрытые (для модерации). */
    public static List<Map<String, Object>> list(int limit, boolean all) throws SQLException {
        String sql = "SELECT id, title, body, tag, image_url, pinned, published, notify_tg, notify_discord, author, "
                + "starts_at, created_at, updated_at FROM news "
                + (all ? "" : "WHERE published = 1 ")
                + "ORDER BY pinned DESC, created_at DESC LIMIT ?";
        List<Map<String, Object>> out = new ArrayList<>();
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, limit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("id", rs.getLong("id"));
                    m.put("title", rs.getString("title"));
                    m.put("body", rs.getString("body"));
                    m.put("tag", rs.getString("tag"));
                    m.put("imageUrl", rs.getString("image_url"));
                    m.put("pinned", rs.getBoolean("pinned"));
                    m.put("notifyTg", rs.getBoolean("notify_tg"));
                    m.put("notifyDiscord", rs.getBoolean("notify_discord"));
                    long startsAt = rs.getLong("starts_at");
                    if (startsAt > 0) m.put("startsAt", startsAt);
                    if (all) {
                        m.put("published", rs.getBoolean("published"));
                        m.put("author", rs.getString("author"));
                    }
                    m.put("createdAt", rs.getLong("created_at"));
                    m.put("updatedAt", rs.getLong("updated_at"));
                    out.add(m);
                }
            }
        }
        return out;
    }

    public static long create(News n, String author) throws SQLException {
        long now = System.currentTimeMillis();
        String sql = "INSERT INTO news (title, body, tag, image_url, pinned, published, notify_tg, notify_discord, author, "
                + "starts_at, created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, n.title());
            ps.setString(2, n.body());
            ps.setString(3, n.tag());
            ps.setString(4, n.imageUrl());
            ps.setBoolean(5, n.pinned());
            ps.setBoolean(6, n.published());
            ps.setBoolean(7, n.notifyTg());
            ps.setBoolean(8, n.notifyDiscord());
            ps.setString(9, author.length() > 32 ? author.substring(0, 32) : author);
            ps.setLong(10, Math.max(0, n.startsAt()));
            ps.setLong(11, now);
            ps.setLong(12, now);
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                return keys.next() ? keys.getLong(1) : 0;
            }
        }
    }

    public static boolean update(long id, News n) throws SQLException {
        String sql = "UPDATE news SET title = ?, body = ?, tag = ?, image_url = ?, pinned = ?, published = ?, "
                + "notify_tg = ?, notify_discord = ?, starts_at = CASE WHEN ? < 0 THEN starts_at ELSE ? END, "
                + "updated_at = ? WHERE id = ?";
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, n.title());
            ps.setString(2, n.body());
            ps.setString(3, n.tag());
            ps.setString(4, n.imageUrl());
            ps.setBoolean(5, n.pinned());
            ps.setBoolean(6, n.published());
            ps.setBoolean(7, n.notifyTg());
            ps.setBoolean(8, n.notifyDiscord());
            ps.setLong(9, n.startsAt());
            ps.setLong(10, n.startsAt());
            ps.setLong(11, System.currentTimeMillis());
            ps.setLong(12, id);
            return ps.executeUpdate() > 0;
        }
    }
}
