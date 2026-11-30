-- Этапы 6–7 беты (30.11.2026): задания недели, «Баг или идея», воронка, время записи матча для D1/D7.
-- core-service создаёт то же сам при старте (DatabaseManager, CREATE TABLE IF NOT EXISTS). Таблицы и данные не удаляются.

CREATE TABLE IF NOT EXISTS weekly_quest_progress (
    uuid VARCHAR(36) NOT NULL,
    week_start DATE NOT NULL,              -- понедельник недели по Москве
    quest_id VARCHAR(24) NOT NULL,         -- matches | kills | captures | revives | logistics
    progress INT NOT NULL DEFAULT 0,
    target INT NOT NULL DEFAULT 0,
    completed_at BIGINT NOT NULL DEFAULT 0, -- epoch ms первого выполнения (награда выдана), 0 — не выполнено
    updated_at BIGINT NOT NULL DEFAULT 0,
    PRIMARY KEY (uuid, week_start, quest_id)
);

CREATE TABLE IF NOT EXISTS player_feedback (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    kind VARCHAR(8) NOT NULL,              -- bug | idea
    uuid VARCHAR(36) NOT NULL,
    name VARCHAR(16) NOT NULL,
    server VARCHAR(64) NOT NULL DEFAULT '',
    map_name VARCHAR(64) NOT NULL DEFAULT '',
    mode VARCHAR(32) NOT NULL DEFAULT '',
    pos VARCHAR(64) NOT NULL DEFAULT '',
    versions VARCHAR(255) NOT NULL DEFAULT '',
    text TEXT NOT NULL,
    log_tail MEDIUMTEXT,                   -- последние ~200 строк лога клиента без токенов/ключей/IP
    status VARCHAR(8) NOT NULL DEFAULT 'open',
    created_at BIGINT NOT NULL,
    closed_at BIGINT NOT NULL DEFAULT 0,
    INDEX idx_feedback_status (status, id),
    INDEX idx_feedback_uuid (uuid, created_at)
);

CREATE TABLE IF NOT EXISTS funnel_events (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    uuid VARCHAR(36) NOT NULL,
    step VARCHAR(16) NOT NULL,             -- lobby | vote | team | squad | kit | deploy
    server VARCHAR(64) NOT NULL DEFAULT '',
    created_at BIGINT NOT NULL,
    INDEX idx_funnel_time (created_at),
    INDEX idx_funnel_uuid (uuid)
);

-- Время записи матча в core (epoch ms); у старых матчей 0 — D1/D7 берёт ended_at.
-- Если колонка уже есть, MySQL ответит ошибкой 1060 — это нормально.
ALTER TABLE match_history ADD COLUMN saved_at BIGINT NOT NULL DEFAULT 0;
