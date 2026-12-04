-- PWP: кланы (docs/SOCIAL_PLAN.md §2). Правила — ClanRules (pwp-logic/src/progress), запись — ClanRepository.
-- Распущенный клан не удаляется: disbanded = 1, tag_key = NULL (тег свободен, журнал и очки целы).
-- core создаёт таблицы сам при старте (DatabaseManager → SocialSchema); вручную: cmd /c "mysql -u <user> -p pwp_core < migration_add_clans.sql"

USE pwp_core;

CREATE TABLE IF NOT EXISTS clans (
    id            BIGINT       AUTO_INCREMENT PRIMARY KEY,
    tag           VARCHAR(5)   NOT NULL,
    tag_key       VARCHAR(5)   NULL,
    name          VARCHAR(24)  NOT NULL,
    description   VARCHAR(200) NOT NULL DEFAULT '',
    leader_uuid   VARCHAR(36)  NOT NULL,
    recruiting    TINYINT      NOT NULL DEFAULT 1,
    created_at    BIGINT       NOT NULL,
    renamed_at    BIGINT       NOT NULL DEFAULT 0,
    pending_tag   VARCHAR(5)   NOT NULL DEFAULT '',
    pending_name  VARCHAR(24)  NOT NULL DEFAULT '',
    pending_at    BIGINT       NOT NULL DEFAULT 0,
    disbanded     TINYINT      NOT NULL DEFAULT 0,
    UNIQUE KEY uq_clans_tag_key (tag_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS clan_members (
    uuid       VARCHAR(36) PRIMARY KEY,
    clan_id    BIGINT      NOT NULL,
    role       VARCHAR(8)  NOT NULL DEFAULT 'MEMBER',
    joined_at  BIGINT      NOT NULL,
    INDEX idx_clan_members_clan (clan_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS clan_requests (
    id          BIGINT      AUTO_INCREMENT PRIMARY KEY,
    clan_id     BIGINT      NOT NULL,
    uuid        VARCHAR(36) NOT NULL,
    kind        VARCHAR(8)  NOT NULL,
    by_uuid     VARCHAR(36) NOT NULL,
    created_at  BIGINT      NOT NULL,
    UNIQUE KEY uq_clan_requests (clan_id, uuid),
    INDEX idx_clan_requests_uuid (uuid)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS clan_cooldowns (
    uuid     VARCHAR(36) PRIMARY KEY,
    left_at  BIGINT      NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS clan_points (
    id          BIGINT       AUTO_INCREMENT PRIMARY KEY,
    clan_id     BIGINT       NOT NULL,
    points      INT          NOT NULL,
    reason      VARCHAR(12)  NOT NULL,
    ref         VARCHAR(32)  NOT NULL DEFAULT '',
    created_at  BIGINT       NOT NULL,
    UNIQUE KEY uq_clan_points_ref (clan_id, reason, ref),
    INDEX idx_clan_points_time (clan_id, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS clan_chat (
    id          BIGINT        AUTO_INCREMENT PRIMARY KEY,
    clan_id     BIGINT        NOT NULL,
    uuid        VARCHAR(36)   NOT NULL,
    name        VARCHAR(16)   NOT NULL,
    text        VARCHAR(200)  NOT NULL,
    created_at  BIGINT        NOT NULL,
    INDEX idx_clan_chat (clan_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS clan_history (
    id          BIGINT       AUTO_INCREMENT PRIMARY KEY,
    clan_id     BIGINT       NOT NULL,
    kind        VARCHAR(24)  NOT NULL,
    actor       VARCHAR(32)  NOT NULL DEFAULT '',
    target      VARCHAR(32)  NOT NULL DEFAULT '',
    created_at  BIGINT       NOT NULL,
    INDEX idx_clan_history (clan_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
