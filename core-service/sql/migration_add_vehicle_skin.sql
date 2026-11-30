-- PWP: скин машины пула (SkinId SBW/FCP, data/fcp/sbw/vehicle_skins/<машина>.json). '' — скин по умолчанию.
-- core добавляет колонку сам при старте (DatabaseManager); файл — для ручного импорта.

USE pwp_core;

ALTER TABLE faction_vehicles
    ADD COLUMN skin VARCHAR(64) NOT NULL DEFAULT ''
    AFTER category;
