package com.pwp.core.db;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Ключ {@code match_history}: в schema.sql и в БД стенда — {@code match_id}; запросы retention/сайта не должны
 * ссылаться на {@code mh.id} (лог стенда 30.11: «Unknown column 'mh.id' in 'ON'», «Unknown column 'id' in 'WHERE'»).
 */
class MatchHistorySqlTest {
    private static List<String> queries(String id) {
        return List.of(
                ProgressRepository.playedMatchesSql(id),
                ProgressRepository.markSavedSql(id),
                PublicStatsRepository.recentMatchesSql(id),
                PublicStatsRepository.recentPlayersSql(id),
                PublicStatsRepository.lastMatchesSql(id),
                PublicStatsRepository.roleCountsSql(id),
                SiteRepository.leaderRowsSql(id, true),
                SiteRepository.matchSql(id),
                SiteRepository.recentSql(id));
    }

    /** Топ и рекорды сайта — только проверенные аккаунты: ник отдаётся лишь им (AccountTrust.Feature.LEADERBOARDS). */
    @Test
    void leadersAndRecordsShowOnlyVerified() {
        for (String sql : List.of(PublicStatsRepository.recentPlayersSql("match_id"), SiteRepository.leaderRowsSql("match_id", true)))
            assertTrue(sql.contains(PublicStatsRepository.RANKED_NICK) && PublicStatsRepository.RANKED_NICK.contains(PlayerRepository.RANKED), sql);
    }

    /** Разминка и стрельбище не идут в статистику; удержание (D1/D7) их считает — человек играл. */
    @Test
    void warmupIsNotInStats() {
        String filter = "NOT IN ('training', 'warmup')";
        for (String sql : List.of(
                PublicStatsRepository.matchCountSql(),
                PublicStatsRepository.recentMatchesSql("match_id"),
                PublicStatsRepository.recentPlayersSql("match_id"),
                PublicStatsRepository.lastMatchesSql("match_id"),
                PublicStatsRepository.roleCountsSql("match_id"),
                SiteRepository.leaderRowsSql("match_id", false),
                SiteRepository.matchSql("match_id"),
                SiteRepository.recentSql("match_id"))) {
            assertTrue(sql.contains(filter), sql);
        }
        assertFalse(ProgressRepository.playedMatchesSql("match_id").contains(filter));
    }

    @Test
    void queriesUseMatchIdKey() {
        for (String sql : queries("match_id")) {
            assertFalse(sql.contains("mh.id "), sql);
            assertFalse(sql.contains("WHERE id ="), sql);
            assertFalse(sql.startsWith("SELECT id,"), sql);
        }
        assertTrue(ProgressRepository.playedMatchesSql("match_id").contains("JOIN match_history mh ON mh.match_id = mp.match_id"));
        assertEquals("UPDATE match_history SET saved_at = ? WHERE match_id = ?", ProgressRepository.markSavedSql("match_id"));
        assertTrue(PublicStatsRepository.lastMatchesSql("match_id").contains("ORDER BY mh.match_id DESC"));
        assertTrue(PublicStatsRepository.recentMatchesSql("match_id").startsWith("SELECT match_id, saved_at"));
    }

    @Test
    void legacyIdKeyStillWorks() {
        assertTrue(ProgressRepository.playedMatchesSql("id").contains("ON mh.id = mp.match_id"));
        assertEquals("UPDATE match_history SET saved_at = ? WHERE id = ?", ProgressRepository.markSavedSql("id"));
    }

    @Test
    void pickPrefersMatchId() {
        assertEquals("match_id", MatchHistorySchema.pick(Set.of("match_id", "map_name")));
        assertEquals("id", MatchHistorySchema.pick(Set.of("id", "map_name", "saved_at")));
        assertEquals("match_id", MatchHistorySchema.pick(Set.of()));
        assertEquals("match_id", MatchHistorySchema.id());
    }

    /** Новая БД, созданная core, и schema.sql — один ключ, и внешний ключ match_players ссылается на него. */
    @Test
    void coreDdlMatchesSchemaSqlKey() throws IOException {
        String schema = Files.readString(Path.of("sql", "schema.sql"), StandardCharsets.UTF_8);
        assertTrue(schema.contains("match_id BIGINT AUTO_INCREMENT PRIMARY KEY"));
        String code = Files.readString(
                Path.of("src", "main", "java", "com", "pwp", "core", "db", "DatabaseManager.java"), StandardCharsets.UTF_8);
        assertTrue(code.contains("\"match_id BIGINT AUTO_INCREMENT PRIMARY KEY,\""));
        assertFalse(code.contains("REFERENCES match_history(id)"));
    }
}
