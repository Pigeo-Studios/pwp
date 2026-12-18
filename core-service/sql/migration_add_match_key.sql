-- PWP (BACKEND_NORMALIZE_PLAN S7): ключ повтора записи матча — одна строка match_history на ключ, повтор
-- /api/v1/match/save не задваивает матч и награды. core добавляет колонку и индекс сам при старте (DatabaseManager);
-- файл — для ручного импорта. У старых строк ключ NULL, а NULL в UNIQUE не сталкиваются: индекс встаёт без чистки.
-- Данные не удаляются.

USE pwp_core;

ALTER TABLE match_history
    ADD COLUMN match_key VARCHAR(120) NULL DEFAULT NULL;

ALTER TABLE match_history
    ADD UNIQUE KEY uq_match_history_key (match_key);
