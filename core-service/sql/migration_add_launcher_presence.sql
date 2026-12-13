-- «Только через лаунчер» (docs/LAUNCH_PROGRAM.md, волна 1): почему отозвана сессия лаунчера (files — файлы игры не
-- совпали с манифестом). Core делает это сам при старте (DatabaseManager); файл — для ручного импорта.
ALTER TABLE anticheat_sessions ADD COLUMN IF NOT EXISTS revoke_reason VARCHAR(32) NOT NULL DEFAULT '' AFTER revoked;
