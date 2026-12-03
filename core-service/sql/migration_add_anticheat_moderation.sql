-- Веб-модерация античита (03.12.2026): кадры только по запросу, вердикты по детектам.
-- core делает то же сам при старте (DatabaseManager); файл — для ручного импорта.
CREATE TABLE IF NOT EXISTS anticheat_screenshot_requests (
    id VARCHAR(40) PRIMARY KEY,
    player_uuid VARCHAR(36) NOT NULL,
    requested_by VARCHAR(64) NOT NULL,
    reason VARCHAR(255) NOT NULL DEFAULT '',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    fulfilled_at DATETIME DEFAULT NULL,
    screenshot_id BIGINT DEFAULT NULL,
    INDEX idx_ac_shotreq_player (player_uuid, fulfilled_at)
);
ALTER TABLE anticheat_detections ADD COLUMN verdict VARCHAR(16) DEFAULT NULL;
ALTER TABLE anticheat_detections ADD COLUMN verdict_by VARCHAR(64) DEFAULT NULL;
ALTER TABLE anticheat_screenshots ADD COLUMN request_id VARCHAR(40) DEFAULT NULL;
ALTER TABLE anticheat_screenshots ADD COLUMN requested_by VARCHAR(64) DEFAULT NULL;
ALTER TABLE anticheat_screenshots ADD COLUMN reason VARCHAR(255) DEFAULT NULL;
