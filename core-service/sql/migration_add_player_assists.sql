-- PWP (этап 4): ассисты в профиль и топы. В match_players колонка была, в player_stats — нет.
-- core добавляет колонку сам при старте (DatabaseManager); файл — для ручного импорта. Данные не удаляются.

USE pwp_core;

ALTER TABLE player_stats
    ADD COLUMN assists INT NOT NULL DEFAULT 0;
