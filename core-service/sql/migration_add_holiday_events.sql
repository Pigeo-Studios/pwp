-- Праздничные события (docs/HOLIDAY_EVENTS_PLAN.md §4). Core создаёт эти таблицы сам при старте
-- (HolidayRepository.TABLES); файл — для ручной выкладки. Данные не трогает.
CREATE TABLE IF NOT EXISTS holiday_events (
    event_id VARCHAR(32) PRIMARY KEY,
    kind VARCHAR(16) NOT NULL,
    enabled TINYINT NOT NULL DEFAULT 0,
    config MEDIUMTEXT NOT NULL,
    rev INT NOT NULL DEFAULT 1,
    exchanged_at BIGINT NOT NULL DEFAULT 0,
    created_at BIGINT NOT NULL DEFAULT 0,
    updated_at BIGINT NOT NULL DEFAULT 0
);
CREATE TABLE IF NOT EXISTS player_event_currency (
    uuid VARCHAR(36) NOT NULL,
    event_id VARCHAR(32) NOT NULL,
    balance BIGINT NOT NULL DEFAULT 0,
    earned BIGINT NOT NULL DEFAULT 0,
    spent BIGINT NOT NULL DEFAULT 0,
    matches INT NOT NULL DEFAULT 0,
    day_key DATE DEFAULT NULL,
    day_earned INT NOT NULL DEFAULT 0,
    exchanged_coins BIGINT NOT NULL DEFAULT 0,
    updated_at BIGINT NOT NULL DEFAULT 0,
    PRIMARY KEY (uuid, event_id),
    INDEX idx_event_currency_event (event_id)
);
CREATE TABLE IF NOT EXISTS player_event_offers (
    uuid VARCHAR(36) NOT NULL,
    event_id VARCHAR(32) NOT NULL,
    day INT NOT NULL,
    items VARCHAR(600) NOT NULL,
    PRIMARY KEY (uuid, event_id, day)
);
CREATE TABLE IF NOT EXISTS player_event_advent (
    uuid VARCHAR(36) NOT NULL,
    event_id VARCHAR(32) NOT NULL,
    opened INT NOT NULL DEFAULT 0,
    day_key DATE DEFAULT NULL,
    day_opened INT NOT NULL DEFAULT 0,
    PRIMARY KEY (uuid, event_id)
);
CREATE TABLE IF NOT EXISTS holiday_goal (
    event_id VARCHAR(32) PRIMARY KEY,
    progress BIGINT NOT NULL DEFAULT 0,
    announced_at BIGINT NOT NULL DEFAULT 0
);
