-- Мультиаккаунты запрещены (решение владельца 13.12.2026, docs/LAUNCH_PROGRAM.md): исключения «один компьютер на
-- двоих» на пару аккаунт–устройство. Core делает это сам при старте (AccountRepository.TABLES); файл — для ручного импорта.
CREATE TABLE IF NOT EXISTS multiaccount_exemptions (player_uuid VARCHAR(36) NOT NULL, hwid VARCHAR(64) NOT NULL, reason VARCHAR(200) NOT NULL DEFAULT '', granted_by VARCHAR(64) NOT NULL DEFAULT '', created_at BIGINT NOT NULL, PRIMARY KEY (player_uuid, hwid), FOREIGN KEY (player_uuid) REFERENCES players(uuid) ON DELETE CASCADE);
