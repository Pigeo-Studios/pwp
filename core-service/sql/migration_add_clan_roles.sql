-- Управление кланом (docs/CLAN_ROLES_PLAN.md §5.2): заместитель (роль DEPUTY в clan_members.role — без изменения
-- схемы), объявление, политика набора, заморозка, автопередача главы, текст заявки, муты в чате клана.
-- core создаёт всё сам при старте (SocialSchema); файл — для ручной развёртки. Повтор ALTER даст «Duplicate column».
-- Импорт с кириллицей: cmd /c "mysql … < migration_add_clan_roles.sql"

CREATE TABLE IF NOT EXISTS clan_mutes (
    clan_id BIGINT NOT NULL,
    uuid VARCHAR(36) NOT NULL,
    until_at BIGINT NOT NULL,
    by_name VARCHAR(32) NOT NULL DEFAULT '',
    created_at BIGINT NOT NULL,
    PRIMARY KEY (clan_id, uuid)
);

ALTER TABLE clans ADD COLUMN motd VARCHAR(200) NOT NULL DEFAULT '';
ALTER TABLE clans ADD COLUMN motd_by VARCHAR(32) NOT NULL DEFAULT '';
ALTER TABLE clans ADD COLUMN motd_at BIGINT NOT NULL DEFAULT 0;
-- -1 — не задано: набор берётся из старого recruiting
ALTER TABLE clans ADD COLUMN join_policy TINYINT NOT NULL DEFAULT -1;
ALTER TABLE clans ADD COLUMN min_join_level INT NOT NULL DEFAULT 1;
ALTER TABLE clans ADD COLUMN frozen TINYINT NOT NULL DEFAULT 0;
ALTER TABLE clans ADD COLUMN frozen_reason VARCHAR(64) NOT NULL DEFAULT '';
ALTER TABLE clans ADD COLUMN frozen_at BIGINT NOT NULL DEFAULT 0;
ALTER TABLE clans ADD COLUMN leader_warned_at BIGINT NOT NULL DEFAULT 0;
ALTER TABLE clan_requests ADD COLUMN message VARCHAR(80) NOT NULL DEFAULT '';
