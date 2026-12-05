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

/**
 * Таблица {@code news} (этап 17b): лента новостей для сайта, лаунчера и игры.
 *
 * <p>Отложенная публикация — {@code publish_at} (мс): до этого момента новость видна только в модерации и пульте,
 * в публичной ленте её нет, боты её не видят. В публичной ленте {@code createdAt} — время появления в ленте
 * ({@code publish_at}): по нему сайт и лаунчер пишут дату, а боты (bots/news_feed.py) решают, что рассылать.
 */
public final class NewsRepository {
    /**
     * {@code notifyTg}/{@code notifyDiscord} — разослать ли ботами (bots/news_feed.py) в Telegram и Discord.
     * {@code startsAt} — начало ивента (мс, только у тега event): лаунчер предложит «Напомнить за 15 мин»;
     * 0 — нет; {@link #KEEP} — при правке не менять (старые формы поле не шлют).
     * {@code publishAt} — когда показать (мс); null или прошлое — сразу (у запланированной — «опубликовать сейчас»,
     * у уже вышедшей время не меняется).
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
            long startsAt,
            Long publishAt) {
        public News(String title, String body, String tag, String imageUrl, boolean pinned, boolean published,
                boolean notifyTg, boolean notifyDiscord, long startsAt) {
            this(title, body, tag, imageUrl, pinned, published, notifyTg, notifyDiscord, startsAt, null);
        }

        public News(String title, String body, String tag, String imageUrl, boolean pinned, boolean published,
                boolean notifyTg, boolean notifyDiscord) {
            this(title, body, tag, imageUrl, pinned, published, notifyTg, notifyDiscord, 0, null);
        }

        /** Время показа ещё не наступило — новость запланирована (не объявлять и не показывать). */
        public boolean scheduled(long now) {
            return publishAt != null && publishAt > now;
        }
    }

    /** {@code startsAt} не прислан — оставить прежний. */
    public static final long KEEP = -1;

    /** Время показа при сохранении: будущее из запроса — как есть, иначе — сейчас. */
    public static long showAt(Long requested, long now) {
        return requested != null && requested > now ? requested : now;
    }

    private NewsRepository() {}

    /**
     * Новые первыми, закреплённые — выше всех; {@code all} — и скрытые и запланированные (для модерации), иначе —
     * только опубликованные, чьё время показа наступило.
     */
    public static List<Map<String, Object>> list(int limit, boolean all) throws SQLException {
        long now = System.currentTimeMillis();
        String sql = "SELECT id, title, body, tag, image_url, pinned, published, notify_tg, notify_discord, author, "
                + "starts_at, created_at, updated_at, publish_at FROM news "
                + (all ? "ORDER BY pinned DESC, publish_at DESC LIMIT ?"
                        : "WHERE published = 1 AND publish_at <= ? ORDER BY pinned DESC, publish_at DESC LIMIT ?");
        List<Map<String, Object>> out = new ArrayList<>();
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement(sql)) {
            if (all) {
                ps.setInt(1, limit);
            } else {
                ps.setLong(1, now);
                ps.setInt(2, limit);
            }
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
                    long publishAt = rs.getLong("publish_at");
                    if (publishAt <= 0) publishAt = rs.getLong("created_at");
                    long startsAt = rs.getLong("starts_at");
                    if (startsAt > 0) m.put("startsAt", startsAt);
                    if (all) {
                        m.put("published", rs.getBoolean("published"));
                        m.put("author", rs.getString("author"));
                        m.put("createdAt", rs.getLong("created_at"));
                        m.put("publishAt", publishAt);
                        m.put("scheduled", publishAt > now);
                    } else {
                        m.put("createdAt", publishAt); // время появления в ленте — его показывают сайт и лаунчер
                    }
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
                + "starts_at, created_at, updated_at, publish_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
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
            ps.setLong(13, showAt(n.publishAt(), now));
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                return keys.next() ? keys.getLong(1) : 0;
            }
        }
    }

    public static boolean update(long id, News n) throws SQLException {
        // время показа: будущее из запроса — переназначить; иначе запланированная выходит сейчас (LEAST),
        // а вышедшая сохраняет своё (правка текста не поднимает новость наверх и не рассылается повторно)
        long now = System.currentTimeMillis();
        boolean future = n.publishAt() != null && n.publishAt() > now;
        String sql = "UPDATE news SET title = ?, body = ?, tag = ?, image_url = ?, pinned = ?, published = ?, "
                + "notify_tg = ?, notify_discord = ?, starts_at = CASE WHEN ? < 0 THEN starts_at ELSE ? END, "
                + "updated_at = ?, "
                + (future ? "publish_at = ? " : "publish_at = LEAST(publish_at, ?) ")
                + "WHERE id = ?";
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
            ps.setLong(11, now);
            ps.setLong(12, future ? n.publishAt() : now);
            ps.setLong(13, id);
            return ps.executeUpdate() > 0;
        }
    }
}
