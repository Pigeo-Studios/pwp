-- «Соц-2» (docs/SOCIAL_PLAN.md §6): настройки сообщества, друзья, ЛС, задания и Discord кланов, вызовы.
-- core создаёт их сам при старте (SocialSchema); файл — для ручной развёртки.
-- Импорт с кириллицей: cmd /c "mysql … < migration_add_social2.sql"

CREATE TABLE IF NOT EXISTS social_config (
    k VARCHAR(64) PRIMARY KEY,
    v INT NOT NULL,
    updated_by VARCHAR(32) NOT NULL DEFAULT '',
    updated_at BIGINT NOT NULL
);

CREATE TABLE IF NOT EXISTS friend_pairs (
    uuid_a VARCHAR(36) NOT NULL,
    uuid_b VARCHAR(36) NOT NULL,
    since BIGINT NOT NULL,
    PRIMARY KEY (uuid_a, uuid_b),
    INDEX idx_friend_pairs_b (uuid_b)
);

CREATE TABLE IF NOT EXISTS friend_requests (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    from_uuid VARCHAR(36) NOT NULL,
    to_uuid VARCHAR(36) NOT NULL,
    created_at BIGINT NOT NULL,
    UNIQUE KEY uq_friend_requests (from_uuid, to_uuid),
    INDEX idx_friend_requests_to (to_uuid)
);

CREATE TABLE IF NOT EXISTS player_blocks (
    uuid VARCHAR(36) NOT NULL,
    blocked_uuid VARCHAR(36) NOT NULL,
    created_at BIGINT NOT NULL,
    PRIMARY KEY (uuid, blocked_uuid),
    INDEX idx_player_blocks_blocked (blocked_uuid)
);

CREATE TABLE IF NOT EXISTS direct_messages (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    from_uuid VARCHAR(36) NOT NULL,
    to_uuid VARCHAR(36) NOT NULL,
    from_name VARCHAR(16) NOT NULL,
    text VARCHAR(200) NOT NULL,
    created_at BIGINT NOT NULL,
    INDEX idx_dm_to (to_uuid, id),
    INDEX idx_dm_pair (from_uuid, to_uuid, id)
);

CREATE TABLE IF NOT EXISTS clan_quest_progress (
    clan_id BIGINT NOT NULL,
    week VARCHAR(10) NOT NULL,
    kind VARCHAR(16) NOT NULL,
    progress INT NOT NULL DEFAULT 0,
    done_at BIGINT NOT NULL DEFAULT 0,
    PRIMARY KEY (clan_id, week, kind)
);

CREATE TABLE IF NOT EXISTS clan_discord (
    clan_id BIGINT PRIMARY KEY,
    guild_id VARCHAR(25) NOT NULL,
    channel_id VARCHAR(25) NOT NULL,
    linked_by VARCHAR(36) NOT NULL,
    linked_at BIGINT NOT NULL,
    UNIQUE KEY uq_clan_discord_channel (channel_id)
);

CREATE TABLE IF NOT EXISTS clan_challenges (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    from_clan BIGINT NOT NULL,
    to_clan BIGINT NOT NULL,
    team_size INT NOT NULL DEFAULT 5,
    status VARCHAR(10) NOT NULL DEFAULT 'PENDING',
    tournament_id BIGINT NOT NULL DEFAULT 0,
    created_by VARCHAR(36) NOT NULL,
    created_at BIGINT NOT NULL,
    decided_at BIGINT NOT NULL DEFAULT 0,
    INDEX idx_clan_challenges_from (from_clan, status),
    INDEX idx_clan_challenges_to (to_clan, status),
    INDEX idx_clan_challenges_t (tournament_id)
);

-- новые колонки старых таблиц (повтор даст «Duplicate column» — это нормально)
ALTER TABLE clans ADD COLUMN xp BIGINT NOT NULL DEFAULT 0;
ALTER TABLE clans ADD COLUMN elo INT NOT NULL DEFAULT 1000;
ALTER TABLE clans ADD COLUMN tag_color INT NOT NULL DEFAULT 0;
ALTER TABLE clan_history ADD COLUMN detail VARCHAR(64) NOT NULL DEFAULT '';
ALTER TABLE clan_history MODIFY COLUMN kind VARCHAR(24) NOT NULL;
ALTER TABLE clan_chat ADD COLUMN source VARCHAR(8) NOT NULL DEFAULT '';
