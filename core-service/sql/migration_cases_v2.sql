-- Кейсы v2 (docs/SKINS_CASES_PLAN.md): экземпляры предметов, аудит открытий, номера.
-- core делает то же сам при старте (DatabaseManager: CREATE TABLE IF NOT EXISTS + migrateAddColumn) — файл для ручного
-- применения на старой БД. Данные не удаляются. Ошибку «Duplicate column name» на повторном запуске можно пропустить.

ALTER TABLE player_cosmetics ADD COLUMN serial INT DEFAULT NULL;
ALTER TABLE player_cosmetics ADD COLUMN wear INT DEFAULT NULL;
ALTER TABLE player_cosmetics ADD COLUMN pattern INT DEFAULT NULL;
ALTER TABLE player_cosmetics ADD COLUMN kills INT NOT NULL DEFAULT 0;
ALTER TABLE player_cosmetics ADD COLUMN nametag VARCHAR(24) DEFAULT NULL;
ALTER TABLE player_cosmetics ADD COLUMN origin_case VARCHAR(64) DEFAULT NULL;
ALTER TABLE player_cosmetics ADD COLUMN salvaged_at DATETIME DEFAULT NULL;

CREATE TABLE IF NOT EXISTS case_openings (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    request_id VARCHAR(36) NOT NULL,
    uuid VARCHAR(36) NOT NULL,
    case_id VARCHAR(64) NOT NULL,
    price INT NOT NULL,
    skin_id VARCHAR(64) NOT NULL,
    grade VARCHAR(16) NOT NULL,
    item_uuid VARCHAR(36) NOT NULL,
    roll DOUBLE NOT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uq_case_openings_request (request_id),
    INDEX idx_case_openings_uuid (uuid),
    INDEX idx_case_openings_grade (grade, created_at),
    FOREIGN KEY (uuid) REFERENCES players(uuid) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS skin_serials (
    skin_id VARCHAR(64) PRIMARY KEY,
    next_serial INT NOT NULL DEFAULT 0
);
