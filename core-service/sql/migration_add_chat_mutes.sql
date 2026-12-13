-- Мут чата в базе (волна 3, находка 7 ROADMAP): общий на все серверы, переживает перезапуск. until_ms — метка «до»
-- (мс), 0 — навсегда; снятие — удаление строки. Core создаёт таблицу сам при старте (DatabaseManager); файл — для
-- ручного импорта.
CREATE TABLE IF NOT EXISTS chat_mutes (uuid VARCHAR(36) PRIMARY KEY, until_ms BIGINT NOT NULL, reason VARCHAR(256) NOT NULL DEFAULT '', muted_by VARCHAR(36) NOT NULL DEFAULT '', created_at BIGINT NOT NULL);
