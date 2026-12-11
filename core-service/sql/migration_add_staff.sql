-- Персонал (docs/STAFF_PLAN.md): переопределения таблицы прав, общий журнал игры и сайта, заметки о игроке,
-- категория наказания (шаблон лестницы). Core создаёт то же сам при старте (StaffRepository.TABLES, DatabaseManager).
CREATE TABLE IF NOT EXISTS staff_permissions (
    perm VARCHAR(48) PRIMARY KEY,
    min_role VARCHAR(16) NOT NULL,
    updated_by VARCHAR(64) NOT NULL DEFAULT '',
    updated_at BIGINT NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS staff_audit (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    at BIGINT NOT NULL,
    actor VARCHAR(64) NOT NULL,
    actor_name VARCHAR(32) NOT NULL DEFAULT '',
    source VARCHAR(16) NOT NULL,
    server VARCHAR(32) NOT NULL DEFAULT '',
    action VARCHAR(96) NOT NULL,
    target VARCHAR(64) NOT NULL DEFAULT '',
    details VARCHAR(512) NOT NULL DEFAULT '',
    result VARCHAR(16) NOT NULL,
    INDEX idx_sa_at (at),
    INDEX idx_sa_actor (actor),
    INDEX idx_sa_target (target)
);

CREATE TABLE IF NOT EXISTS staff_notes (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    player_uuid VARCHAR(36) NOT NULL,
    author VARCHAR(64) NOT NULL,
    author_name VARCHAR(32) NOT NULL DEFAULT '',
    text VARCHAR(500) NOT NULL,
    created_at BIGINT NOT NULL,
    INDEX idx_sn_player (player_uuid)
);

ALTER TABLE punishment_history ADD COLUMN IF NOT EXISTS category VARCHAR(24) DEFAULT NULL AFTER type;
