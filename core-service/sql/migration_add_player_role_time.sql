-- PWP: время игры ролями — ранги ролей (фича 9 AAS, docs/AAS_FEATURES.md). Ключ роли — имя кита без фракции
-- (RoleRank.roleKey: rifleman, medic, drone_operator…). Начисляет запись матча (MatchController), боты не пишутся.
-- core создаёт таблицу сам при старте (DatabaseManager); вручную: cmd /c "mysql -u <user> -p pwp_core < migration_add_player_role_time.sql"

USE pwp_core;

CREATE TABLE IF NOT EXISTS player_role_time (
    player_uuid  VARCHAR(36)  NOT NULL,
    role         VARCHAR(32)  NOT NULL,
    seconds      BIGINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (player_uuid, role)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
