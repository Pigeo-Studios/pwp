package com.pwp.core.db;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Управление кланом ({@code docs/CLAN_ROLES_PLAN.md} §5.2): колонки, которые читает {@link ClanRepository}, core
 * добавляет сам ({@link SocialSchema#migrations()}), и они же есть в {@code sql/schema.sql} и
 * {@code sql/migration_add_clan_roles.sql}. Только добавление: ни DROP, ни DELETE данных.
 */
class ClanRolesSchemaTest {
    private static final List<String> COLUMNS = List.of(
            "clans ADD COLUMN motd ",
            "clans ADD COLUMN motd_by ",
            "clans ADD COLUMN motd_at ",
            "clans ADD COLUMN join_policy ",
            "clans ADD COLUMN min_join_level ",
            "clans ADD COLUMN frozen ",
            "clans ADD COLUMN frozen_reason ",
            "clans ADD COLUMN frozen_at ",
            "clans ADD COLUMN leader_warned_at ",
            "clan_requests ADD COLUMN message ");

    @Test
    void migrationsAddEveryColumnInCodeAndSql() throws IOException {
        String code = String.join("\n", SocialSchema.migrations());
        String schema = Files.readString(Path.of("sql", "schema.sql"), StandardCharsets.UTF_8);
        String file = Files.readString(Path.of("sql", "migration_add_clan_roles.sql"), StandardCharsets.UTF_8);
        for (String col : COLUMNS) {
            assertTrue(code.contains("ALTER TABLE " + col), "SocialSchema без " + col);
            assertTrue(schema.contains("ALTER TABLE " + col), "schema.sql без " + col);
            assertTrue(file.contains("ALTER TABLE " + col), "migration_add_clan_roles.sql без " + col);
        }
        // старые кланы: политика -1 — «брать recruiting», без UPDATE при старте
        assertTrue(code.contains("join_policy TINYINT NOT NULL DEFAULT -1"));
    }

    @Test
    void mutesTableCreatedEverywhere() throws IOException {
        String tables = String.join("\n", SocialSchema.tables());
        assertTrue(tables.contains("CREATE TABLE IF NOT EXISTS clan_mutes ("));
        assertTrue(Files.readString(Path.of("sql", "schema.sql"), StandardCharsets.UTF_8)
                .contains("CREATE TABLE IF NOT EXISTS clan_mutes ("));
    }

    @Test
    void nothingIsDropped() throws IOException {
        String file = Files.readString(Path.of("sql", "migration_add_clan_roles.sql"), StandardCharsets.UTF_8)
                .toUpperCase(java.util.Locale.ROOT);
        assertFalse(file.contains("DROP "));
        assertFalse(file.contains("DELETE "));
        for (String m : SocialSchema.migrations()) assertFalse(m.toUpperCase(java.util.Locale.ROOT).contains("DROP "));
    }

    @Test
    void moderationStaysOutOfDiscord() {
        assertTrue(ClanRepository.discordHidden("admin_freeze"));
        assertTrue(ClanRepository.discordHidden("mute"));
        assertTrue(ClanRepository.discordHidden("settings"));
        assertFalse(ClanRepository.discordHidden("promote_deputy"));
        assertFalse(ClanRepository.discordHidden("join"));
    }
}
