package com.pwp.core.db;

/**
 * Таблицы кланов и турниров ({@code docs/SOCIAL_PLAN.md}): те же колонки, что в {@code sql/migration_add_clans.sql}, {@code migration_add_tournaments.sql} и
 * {@code sql/schema.sql}. Создаёт {@link DatabaseManager} при старте ({@code CREATE TABLE IF NOT EXISTS}, индексы внутри
 * CREATE). Распущенный клан не удаляется: {@code disbanded = 1}, {@code tag_key = NULL} (тег свободен, история цела).
 */
public final class SocialSchema {
    private SocialSchema() {}

    static String[] tables() {
        return new String[] {
            "CREATE TABLE IF NOT EXISTS clans ("
                    + "id BIGINT AUTO_INCREMENT PRIMARY KEY, "
                    + "tag VARCHAR(5) NOT NULL, "
                    + "tag_key VARCHAR(5) NULL, "
                    + "name VARCHAR(24) NOT NULL, "
                    + "description VARCHAR(200) NOT NULL DEFAULT '', "
                    + "leader_uuid VARCHAR(36) NOT NULL, "
                    + "recruiting TINYINT NOT NULL DEFAULT 1, "
                    + "created_at BIGINT NOT NULL, "
                    + "renamed_at BIGINT NOT NULL DEFAULT 0, "
                    + "pending_tag VARCHAR(5) NOT NULL DEFAULT '', "
                    + "pending_name VARCHAR(24) NOT NULL DEFAULT '', "
                    + "pending_at BIGINT NOT NULL DEFAULT 0, "
                    + "disbanded TINYINT NOT NULL DEFAULT 0, "
                    + "UNIQUE KEY uq_clans_tag_key (tag_key))",
            "CREATE TABLE IF NOT EXISTS clan_members ("
                    + "uuid VARCHAR(36) PRIMARY KEY, "
                    + "clan_id BIGINT NOT NULL, "
                    + "role VARCHAR(8) NOT NULL DEFAULT 'MEMBER', "
                    + "joined_at BIGINT NOT NULL, "
                    + "INDEX idx_clan_members_clan (clan_id))",
            // приглашение (клан → игрок) или заявка (игрок → клан); одна запись на пару клан+игрок
            "CREATE TABLE IF NOT EXISTS clan_requests ("
                    + "id BIGINT AUTO_INCREMENT PRIMARY KEY, "
                    + "clan_id BIGINT NOT NULL, "
                    + "uuid VARCHAR(36) NOT NULL, "
                    + "kind VARCHAR(8) NOT NULL, "
                    + "by_uuid VARCHAR(36) NOT NULL, "
                    + "created_at BIGINT NOT NULL, "
                    + "UNIQUE KEY uq_clan_requests (clan_id, uuid), "
                    + "INDEX idx_clan_requests_uuid (uuid))",
            // кулдаун смены клана: когда игрок последний раз вышел/был исключён
            "CREATE TABLE IF NOT EXISTS clan_cooldowns ("
                    + "uuid VARCHAR(36) PRIMARY KEY, "
                    + "left_at BIGINT NOT NULL)",
            // очки сезона: матч (ref = id матча) или турнир (ref = t<id>)
            "CREATE TABLE IF NOT EXISTS clan_points ("
                    + "id BIGINT AUTO_INCREMENT PRIMARY KEY, "
                    + "clan_id BIGINT NOT NULL, "
                    + "points INT NOT NULL, "
                    + "reason VARCHAR(12) NOT NULL, "
                    + "ref VARCHAR(32) NOT NULL DEFAULT '', "
                    + "created_at BIGINT NOT NULL, "
                    + "UNIQUE KEY uq_clan_points_ref (clan_id, reason, ref), "
                    + "INDEX idx_clan_points_time (clan_id, created_at))",
            "CREATE TABLE IF NOT EXISTS clan_chat ("
                    + "id BIGINT AUTO_INCREMENT PRIMARY KEY, "
                    + "clan_id BIGINT NOT NULL, "
                    + "uuid VARCHAR(36) NOT NULL, "
                    + "name VARCHAR(16) NOT NULL, "
                    + "text VARCHAR(200) NOT NULL, "
                    + "created_at BIGINT NOT NULL, "
                    + "INDEX idx_clan_chat (clan_id, id))",
            // журнал клана для страницы на сайте: создан, вступил, вышел, исключён, повышен, переименован…
            "CREATE TABLE IF NOT EXISTS clan_history ("
                    + "id BIGINT AUTO_INCREMENT PRIMARY KEY, "
                    + "clan_id BIGINT NOT NULL, "
                    + "kind VARCHAR(16) NOT NULL, "
                    + "actor VARCHAR(32) NOT NULL DEFAULT '', "
                    + "target VARCHAR(32) NOT NULL DEFAULT '', "
                    + "created_at BIGINT NOT NULL, "
                    + "INDEX idx_clan_history (clan_id, id))",
            // ── турниры: сетка не хранится — её считает Bracket из посева (seeds) и итогов матчей ──
            "CREATE TABLE IF NOT EXISTS tournaments ("
                    + "id BIGINT AUTO_INCREMENT PRIMARY KEY, "
                    + "title VARCHAR(48) NOT NULL, "
                    + "description VARCHAR(300) NOT NULL DEFAULT '', "
                    + "format VARCHAR(8) NOT NULL DEFAULT 'single', "
                    + "kind VARCHAR(8) NOT NULL DEFAULT 'clan', "
                    + "team_size INT NOT NULL DEFAULT 5, "
                    + "max_teams INT NOT NULL DEFAULT 16, "
                    + "map_name VARCHAR(48) NOT NULL DEFAULT '', "
                    + "mode VARCHAR(16) NOT NULL DEFAULT 'micro', "
                    + "starts_at BIGINT NOT NULL DEFAULT 0, "
                    + "status VARCHAR(12) NOT NULL DEFAULT 'DRAFT', "
                    + "seeds VARCHAR(1024) NOT NULL DEFAULT '', "
                    + "created_by VARCHAR(32) NOT NULL DEFAULT '', "
                    + "created_at BIGINT NOT NULL, "
                    + "updated_at BIGINT NOT NULL, "
                    + "INDEX idx_tournaments_status (status))",
            "CREATE TABLE IF NOT EXISTS tournament_teams ("
                    + "id BIGINT AUTO_INCREMENT PRIMARY KEY, "
                    + "tournament_id BIGINT NOT NULL, "
                    + "name VARCHAR(24) NOT NULL, "
                    + "clan_id BIGINT NOT NULL DEFAULT 0, "
                    + "captain_uuid VARCHAR(36) NOT NULL, "
                    + "code VARCHAR(8) NOT NULL DEFAULT '', "
                    + "created_at BIGINT NOT NULL, "
                    + "UNIQUE KEY uq_tournament_team_name (tournament_id, name), "
                    + "INDEX idx_tournament_teams (tournament_id))",
            "CREATE TABLE IF NOT EXISTS tournament_roster ("
                    + "tournament_id BIGINT NOT NULL, "
                    + "team_id BIGINT NOT NULL, "
                    + "uuid VARCHAR(36) NOT NULL, "
                    + "joined_at BIGINT NOT NULL, "
                    + "PRIMARY KEY (tournament_id, uuid), "
                    + "INDEX idx_tournament_roster_team (team_id))",
            // итог матча сетки (match_idx — индекс Bracket.Spec); state live — матч запущен лобби, done — сыгран
            "CREATE TABLE IF NOT EXISTS tournament_results ("
                    + "tournament_id BIGINT NOT NULL, "
                    + "match_idx INT NOT NULL, "
                    + "state VARCHAR(8) NOT NULL, "
                    + "winner BIGINT NOT NULL DEFAULT 0, "
                    + "server VARCHAR(64) NOT NULL DEFAULT '', "
                    + "by_name VARCHAR(32) NOT NULL DEFAULT '', "
                    + "updated_at BIGINT NOT NULL, "
                    + "PRIMARY KEY (tournament_id, match_idx))",
            // лента событий (сайт, боты): без uuid
            "CREATE TABLE IF NOT EXISTS tournament_events ("
                    + "id BIGINT AUTO_INCREMENT PRIMARY KEY, "
                    + "tournament_id BIGINT NOT NULL, "
                    + "kind VARCHAR(16) NOT NULL, "
                    + "text VARCHAR(200) NOT NULL DEFAULT '', "
                    + "created_at BIGINT NOT NULL, "
                    + "INDEX idx_tournament_events (tournament_id, id))"
        };
    }
}
