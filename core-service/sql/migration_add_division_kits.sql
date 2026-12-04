-- Свои лимиты ролей и киты дивизии (core добавляет эти колонки и сам при старте).
USE pwp_core;
ALTER TABLE faction_divisions ADD COLUMN role_limits TEXT NULL;
ALTER TABLE faction_divisions ADD COLUMN kits MEDIUMTEXT NULL;
