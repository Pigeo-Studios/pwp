package com.pwp.core.db;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

/**
 * Ключ повтора записи матча ({@code match_history.match_key} UNIQUE, BACKEND_NORMALIZE_PLAN S7): откуда берётся,
 * как пишется и что миграция не роняет старт на старой БД.
 */
class MatchKeyTest {

    @Test
    void keyFromBodyThenHeader() {
        assertEquals("m-1234abcd:match", MatchRepository.matchKey("m-1234abcd:match", "other-key-123"));
        assertEquals("m-1234abcd:match", MatchRepository.matchKey(null, "m-1234abcd:match"));
        assertEquals("m-1234abcd:match", MatchRepository.matchKey("  ", " m-1234abcd:match "));
        // мусор (пробелы внутри, кавычки, коротко, длинно) — ключа нет: матч пишется как раньше
        assertNull(MatchRepository.matchKey("bad key", null));
        assertNull(MatchRepository.matchKey("short", "x'; --"));
        assertNull(MatchRepository.matchKey("a".repeat(121), null));
        assertNull(MatchRepository.matchKey(null, null));
    }

    @Test
    void insertWritesKeyOnlyWhenGiven() {
        String plain = MatchRepository.insertSql(false);
        String keyed = MatchRepository.insertSql(true);
        assertFalse(plain.contains("match_key"), plain);
        assertTrue(keyed.contains(", match_key)"), keyed);
        assertEquals(count(plain, '?') + 1, count(keyed, '?'));
        assertEquals("SELECT match_id FROM match_history WHERE match_key = ?", MatchRepository.findByKeySql("match_id"));
        assertEquals("SELECT id FROM match_history WHERE match_key = ?", MatchRepository.findByKeySql("id"));
    }

    /** Колонка — nullable (старые строки без ключа), индекс — отдельным ALTER, ошибка которого не роняет старт. */
    @Test
    void migrationIsSafeOnOldDatabase() throws IOException {
        String src = Files.readString(
                Path.of("src/main/java/com/pwp/core/db/DatabaseManager.java"), StandardCharsets.UTF_8);
        assertTrue(src.contains("ADD COLUMN match_key VARCHAR(120) NULL DEFAULT NULL"));
        int idx = src.indexOf("ADD UNIQUE KEY uq_match_history_key (match_key)");
        assertTrue(idx > 0);
        assertTrue(src.indexOf("migrationFailed(e)", idx) - idx < 120, "ошибка индекса — в migrationFailed, не наружу");
        // колонку видит detect (он идёт после миграции): без неё матч пишется без ключа
        assertTrue(src.indexOf("MatchHistorySchema.detect(c)") > idx);
        String schema = Files.readString(Path.of("sql/schema.sql"), StandardCharsets.UTF_8);
        assertTrue(schema.contains("UNIQUE KEY uq_match_history_key (match_key)"));
    }

    private static long count(String s, char ch) {
        return s.chars().filter(x -> x == ch).count();
    }
}
