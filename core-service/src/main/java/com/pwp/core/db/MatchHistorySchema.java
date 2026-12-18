package com.pwp.core.db;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Ключ таблицы {@code match_history}: в {@code sql/schema.sql} (и в БД стенда, залитых из него) — {@code match_id},
 * а core до 30.11.2026 создавал таблицу с {@code id}. Запросы с джойном/WHERE по ключу берут имя отсюда
 * ({@link #id()}), иначе на одной из схем — «Unknown column» и 500 (retention, сайт). Данные не меняются.
 */
public final class MatchHistorySchema {
    private static final Logger LOG = LoggerFactory.getLogger(MatchHistorySchema.class);

    public static final String MATCH_ID = "match_id";
    public static final String LEGACY_ID = "id";

    /** Колонка ключа повтора записи матча (UNIQUE): одна строка на ключ, повтор не задваивает матч и награды. */
    public static final String MATCH_KEY = "match_key";

    private static volatile String idColumn = MATCH_ID;

    /** Есть ли в БД колонка {@link #MATCH_KEY}: миграция не прошла — матч пишется без ключа, как раньше. */
    private static volatile boolean hasMatchKey;

    private MatchHistorySchema() {}

    /** Колонка-ключ {@code match_history} текущей БД. */
    public static String id() {
        return idColumn;
    }

    public static boolean hasMatchKey() {
        return hasMatchKey;
    }

    /** Выбор ключа по набору колонок таблицы: {@code match_id}, если есть; иначе {@code id}; пусто — {@code match_id}. */
    static String pick(Set<String> columns) {
        if (columns.contains(MATCH_ID)) return MATCH_ID;
        if (columns.contains(LEGACY_ID)) return LEGACY_ID;
        return MATCH_ID;
    }

    /** Читает колонки {@code match_history} из information_schema (на старте core, после создания таблиц). */
    static void detect(Connection c) {
        Set<String> cols = new HashSet<>();
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT COLUMN_NAME FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = ? AND TABLE_NAME = 'match_history'")) {
            ps.setString(1, c.getCatalog());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) cols.add(rs.getString(1).toLowerCase(Locale.ROOT));
            }
        } catch (Exception e) {
            LOG.warn("Колонки match_history не прочитаны, ключ по умолчанию {}: {}", MATCH_ID, e.getMessage());
            return;
        }
        idColumn = pick(cols);
        hasMatchKey = cols.contains(MATCH_KEY);
        LOG.info("match_history: ключ {}, ключ повтора {}", idColumn, hasMatchKey ? "есть" : "нет");
    }
}
