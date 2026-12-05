-- PWP: турниры (docs/SOCIAL_PLAN.md §3). Правила — TournamentRules, сетка — Bracket (pwp-logic/src/progress);
-- сетка не хранится — её считает Bracket из посева (tournaments.seeds) и итогов (tournament_results).
-- core создаёт таблицы сам при старте (DatabaseManager → SocialSchema); вручную: cmd /c "mysql -u <user> -p pwp_core < migration_add_tournaments.sql"

USE pwp_core;

CREATE TABLE IF NOT EXISTS tournaments (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    title VARCHAR(48) NOT NULL,
    description VARCHAR(300) NOT NULL DEFAULT '',
    format VARCHAR(8) NOT NULL DEFAULT 'single',
    kind VARCHAR(8) NOT NULL DEFAULT 'clan',
    team_size INT NOT NULL DEFAULT 5,
    max_teams INT NOT NULL DEFAULT 16,
    map_name VARCHAR(48) NOT NULL DEFAULT '',
    mode VARCHAR(16) NOT NULL DEFAULT 'micro',
    starts_at BIGINT NOT NULL DEFAULT 0,
    status VARCHAR(12) NOT NULL DEFAULT 'DRAFT',
    seeds VARCHAR(1024) NOT NULL DEFAULT '',
    created_by VARCHAR(32) NOT NULL DEFAULT '',
    created_at BIGINT NOT NULL,
    updated_at BIGINT NOT NULL,
    INDEX idx_tournaments_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS tournament_teams (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    tournament_id BIGINT NOT NULL,
    name VARCHAR(24) NOT NULL,
    clan_id BIGINT NOT NULL DEFAULT 0,
    captain_uuid VARCHAR(36) NOT NULL,
    code VARCHAR(8) NOT NULL DEFAULT '',
    created_at BIGINT NOT NULL,
    UNIQUE KEY uq_tournament_team_name (tournament_id, name),
    INDEX idx_tournament_teams (tournament_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS tournament_roster (
    tournament_id BIGINT NOT NULL,
    team_id BIGINT NOT NULL,
    uuid VARCHAR(36) NOT NULL,
    joined_at BIGINT NOT NULL,
    PRIMARY KEY (tournament_id, uuid),
    INDEX idx_tournament_roster_team (team_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS tournament_results (
    tournament_id BIGINT NOT NULL,
    match_idx INT NOT NULL,
    state VARCHAR(8) NOT NULL,
    winner BIGINT NOT NULL DEFAULT 0,
    server VARCHAR(64) NOT NULL DEFAULT '',
    by_name VARCHAR(32) NOT NULL DEFAULT '',
    updated_at BIGINT NOT NULL,
    PRIMARY KEY (tournament_id, match_idx)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS tournament_events (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    tournament_id BIGINT NOT NULL,
    kind VARCHAR(16) NOT NULL,
    text VARCHAR(200) NOT NULL DEFAULT '',
    created_at BIGINT NOT NULL,
    INDEX idx_tournament_events (tournament_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
