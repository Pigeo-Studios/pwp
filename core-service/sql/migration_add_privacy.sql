-- Приватность игрока и клана (pwp-logic Privacy): кто видит профиль и «в сети», кто зовёт в друзья, пишет, зовёт в
-- пати и клан; состав клана — всем или только бойцам. core создаёт это сам при старте (SocialSchema); файл — для
-- ручной развёртки. Импорт: cmd /c "mysql … < migration_add_privacy.sql"

CREATE TABLE IF NOT EXISTS player_privacy (
    uuid VARCHAR(36) PRIMARY KEY,
    settings VARCHAR(160) NOT NULL,
    updated_at BIGINT NOT NULL
);

ALTER TABLE clans ADD COLUMN roster_privacy TINYINT NOT NULL DEFAULT 0;
