package com.pwp.core.db;

import com.pwp.api.social.SocialConfig;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Настройки сообщества в БД core ({@code social_config}, {@code docs/SOCIAL_PLAN.md} §6.6). Хранятся только поля, отличные
 * от умолчания {@link SocialConfig}; чтение — из памяти (перечитывается раз в 30 с, чтобы правка с другого процесса не
 * терялась), запись — сразу в БД и в память.
 */
public final class SocialConfigStore {
    private static final Logger LOG = LoggerFactory.getLogger(SocialConfigStore.class);
    private static final long RELOAD_MS = 30_000;

    private static volatile SocialConfig current = SocialConfig.defaults();
    private static volatile long loadedAt;

    private SocialConfigStore() {}

    /** Текущие настройки (без БД — умолчания). */
    public static SocialConfig get() {
        long now = System.currentTimeMillis();
        if (now - loadedAt > RELOAD_MS) reload(now);
        return current;
    }

    private static synchronized void reload(long now) {
        if (now - loadedAt <= RELOAD_MS) return;
        loadedAt = now;
        Map<String, Object> raw = new LinkedHashMap<>();
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement("SELECT k, v FROM social_config");
                ResultSet rs = ps.executeQuery()) {
            while (rs.next()) raw.put(rs.getString(1), rs.getInt(2));
            current = SocialConfig.fromMap(raw);
        } catch (Exception e) {
            // нет БД (тесты) или таблица ещё не создана — остаются прежние значения
            LOG.debug("social_config не прочитан: {}", e.getMessage());
        }
    }

    /**
     * Записать поле. Значение, равное умолчанию, удаляет строку (в БД — только отличия). Возвращает код отказа
     * ({@link SocialConfig#deny}) или null.
     */
    public static synchronized String set(String key, int value, String by, long now) throws SQLException {
        String deny = SocialConfig.deny(key, value);
        if (deny != null) return deny;
        try (Connection c = DatabaseManager.getConnection()) {
            if (value == SocialConfig.field(key).def()) {
                try (PreparedStatement ps = c.prepareStatement("DELETE FROM social_config WHERE k = ?")) {
                    ps.setString(1, key);
                    ps.executeUpdate();
                }
            } else {
                try (PreparedStatement ps = c.prepareStatement(
                        "REPLACE INTO social_config (k, v, updated_by, updated_at) VALUES (?, ?, ?, ?)")) {
                    ps.setString(1, key);
                    ps.setInt(2, value);
                    ps.setString(3, by == null ? "" : (by.length() > 32 ? by.substring(0, 32) : by));
                    ps.setLong(4, now);
                    ps.executeUpdate();
                }
            }
        }
        current = current.with(key, value);
        return null;
    }
}
