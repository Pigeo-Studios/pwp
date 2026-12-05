-- PWP (03.12): счётчики матча, которые мод считал, но не отправлял: командная игра (ФОБы, ралли, спавны на
-- своём, разрушенное вражеское, защита точек, подвоз, помощь по технике), стройка, тимкиллы, серия, время жизни,
-- лидерство. core добавляет колонки сам при старте (DatabaseManager → MatchPlayerColumns.migrations); файл — для
-- ручного импорта. Колонка уже есть — MySQL ответит «Duplicate column» (1060), это не ошибка. Данные не удаляются.

USE pwp_core;

ALTER TABLE match_players ADD COLUMN team_kills INT NOT NULL DEFAULT 0;
ALTER TABLE match_players ADD COLUMN best_kill_streak INT NOT NULL DEFAULT 0;
ALTER TABLE match_players ADD COLUMN survival_time BIGINT NOT NULL DEFAULT 0;
ALTER TABLE match_players ADD COLUMN led_squad INT NOT NULL DEFAULT 0;
ALTER TABLE match_players ADD COLUMN build_ticks INT NOT NULL DEFAULT 0;
ALTER TABLE match_players ADD COLUMN logistics_points INT NOT NULL DEFAULT 0;
ALTER TABLE match_players ADD COLUMN fobs_built INT NOT NULL DEFAULT 0;
ALTER TABLE match_players ADD COLUMN rallies_placed INT NOT NULL DEFAULT 0;
ALTER TABLE match_players ADD COLUMN spawns_on INT NOT NULL DEFAULT 0;
ALTER TABLE match_players ADD COLUMN fob_kills INT NOT NULL DEFAULT 0;
ALTER TABLE match_players ADD COLUMN rally_kills INT NOT NULL DEFAULT 0;
ALTER TABLE match_players ADD COLUMN defends INT NOT NULL DEFAULT 0;
ALTER TABLE match_players ADD COLUMN transports INT NOT NULL DEFAULT 0;
ALTER TABLE match_players ADD COLUMN vehicle_assists INT NOT NULL DEFAULT 0;

ALTER TABLE player_stats ADD COLUMN build_ticks INT NOT NULL DEFAULT 0;
ALTER TABLE player_stats ADD COLUMN fobs_built INT NOT NULL DEFAULT 0;
ALTER TABLE player_stats ADD COLUMN rallies_placed INT NOT NULL DEFAULT 0;
ALTER TABLE player_stats ADD COLUMN spawns_on INT NOT NULL DEFAULT 0;
ALTER TABLE player_stats ADD COLUMN fob_kills INT NOT NULL DEFAULT 0;
ALTER TABLE player_stats ADD COLUMN rally_kills INT NOT NULL DEFAULT 0;
ALTER TABLE player_stats ADD COLUMN defends INT NOT NULL DEFAULT 0;
ALTER TABLE player_stats ADD COLUMN transports INT NOT NULL DEFAULT 0;
ALTER TABLE player_stats ADD COLUMN vehicle_assists INT NOT NULL DEFAULT 0;
