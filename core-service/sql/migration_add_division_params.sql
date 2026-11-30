-- PWP: параметры дивизии (фича 8 AAS, docs/AAS_FEATURES.md): лимит ФОБов команды, прибавка к сбросу снабжения
-- командира, стартовые тикеты. 0 — по умолчанию (базовый лимит, базовый сброс, тикеты карты). Данные не меняются.
-- core добавляет колонки сам при старте (DatabaseManager); вручную: cmd /c "mysql -u <user> -p pwp_core < migration_add_division_params.sql"

USE pwp_core;

ALTER TABLE faction_divisions ADD COLUMN max_fobs INT NOT NULL DEFAULT 0;
ALTER TABLE faction_divisions ADD COLUMN supply_bonus INT NOT NULL DEFAULT 0;
ALTER TABLE faction_divisions ADD COLUMN start_tickets INT NOT NULL DEFAULT 0;
