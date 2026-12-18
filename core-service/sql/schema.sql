-- PWP Core Service Database Schema
-- MySQL 8.0+

CREATE DATABASE IF NOT EXISTS pwp_core CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
USE pwp_core;

-- ============================================================
-- 1. ИГРОКИ
-- ============================================================
CREATE TABLE players (
    uuid VARCHAR(36) PRIMARY KEY,
    nickname VARCHAR(32) NOT NULL,
    first_join DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_join DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    donate_tier VARCHAR(16) NOT NULL DEFAULT 'NONE',
    role VARCHAR(16) NOT NULL DEFAULT 'PLAYER',
    is_banned BOOLEAN NOT NULL DEFAULT FALSE,
    ban_reason TEXT
);

CREATE TABLE player_stats (
    uuid VARCHAR(36) PRIMARY KEY,

    -- Combat
    kills INT NOT NULL DEFAULT 0,
    deaths INT NOT NULL DEFAULT 0,
    assists INT NOT NULL DEFAULT 0,
    kill_streak_best INT NOT NULL DEFAULT 0,
    headshots INT NOT NULL DEFAULT 0,
    teamkills INT NOT NULL DEFAULT 0,

    -- Score / Progression
    total_score BIGINT NOT NULL DEFAULT 0,
    score_per_minute DOUBLE NOT NULL DEFAULT 0,

    -- Vehicles
    vehicle_kills INT NOT NULL DEFAULT 0,
    vehicles_destroyed INT NOT NULL DEFAULT 0,
    vehicles_driven INT NOT NULL DEFAULT 0,

    -- Teamplay
    revives INT NOT NULL DEFAULT 0,
    healing_done BIGINT NOT NULL DEFAULT 0,
    supplies_delivered INT NOT NULL DEFAULT 0,
    hub_builds INT NOT NULL DEFAULT 0,
    rally_points_placed INT NOT NULL DEFAULT 0,

    -- Objectives
    captures INT NOT NULL DEFAULT 0,
    defends INT NOT NULL DEFAULT 0,

    -- Match history
    wins INT NOT NULL DEFAULT 0,
    losses INT NOT NULL DEFAULT 0,
    games_played INT NOT NULL DEFAULT 0,
    playtime_seconds BIGINT NOT NULL DEFAULT 0,

    -- Accuracy
    shots_fired INT NOT NULL DEFAULT 0,
    shots_hit INT NOT NULL DEFAULT 0,
    longest_kill_distance DOUBLE NOT NULL DEFAULT 0,
    distance_traveled BIGINT NOT NULL DEFAULT 0,

    -- Leadership
    time_as_squad_leader BIGINT NOT NULL DEFAULT 0,
    time_as_commander BIGINT NOT NULL DEFAULT 0,

    -- Командная игра за всё время (мод, 03.12; defends — выше; core: MatchPlayerColumns.CAREER)
    build_ticks INT NOT NULL DEFAULT 0,
    fobs_built INT NOT NULL DEFAULT 0,
    rallies_placed INT NOT NULL DEFAULT 0,
    spawns_on INT NOT NULL DEFAULT 0,
    fob_kills INT NOT NULL DEFAULT 0,
    rally_kills INT NOT NULL DEFAULT 0,
    transports INT NOT NULL DEFAULT 0,
    vehicle_assists INT NOT NULL DEFAULT 0,

    FOREIGN KEY (uuid) REFERENCES players(uuid) ON DELETE CASCADE
);

-- ============================================================
-- 2. ВАЛЮТА
-- ============================================================
CREATE TABLE player_currency (
    uuid VARCHAR(36) PRIMARY KEY,
    coins BIGINT NOT NULL DEFAULT 0,
    total_earned BIGINT NOT NULL DEFAULT 0,
    total_spent BIGINT NOT NULL DEFAULT 0,
    FOREIGN KEY (uuid) REFERENCES players(uuid) ON DELETE CASCADE
);

-- ============================================================
-- 3. XP / РАНГИ
-- ============================================================
CREATE TABLE player_xp (
    uuid VARCHAR(36) PRIMARY KEY,
    xp BIGINT NOT NULL DEFAULT 0,
    level INT NOT NULL DEFAULT 1,
    prestige INT NOT NULL DEFAULT 0,
    FOREIGN KEY (uuid) REFERENCES players(uuid) ON DELETE CASCADE
);

CREATE TABLE rank_definitions (
    rank_id INT PRIMARY KEY AUTO_INCREMENT,
    rank_name VARCHAR(32) NOT NULL,
    xp_required BIGINT NOT NULL,
    level_required INT NOT NULL DEFAULT 1,
    kits_unlocked JSON,
    description TEXT
);

-- Игроки и их прогресс по рангам
CREATE TABLE player_ranks (
    uuid VARCHAR(36),
    rank_id INT NOT NULL,
    unlocked_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (uuid, rank_id),
    FOREIGN KEY (uuid) REFERENCES players(uuid) ON DELETE CASCADE,
    FOREIGN KEY (rank_id) REFERENCES rank_definitions(rank_id) ON DELETE CASCADE
);

-- ============================================================
-- 4. ТЕХНИКА / АНЛОКИ
-- ============================================================
CREATE TABLE vehicle_unlocks (
    vehicle_id VARCHAR(64) PRIMARY KEY,
    display_name VARCHAR(64) NOT NULL,
    vehicle_type VARCHAR(32) NOT NULL,
    rank_required INT NOT NULL DEFAULT 1,
    xp_required BIGINT NOT NULL DEFAULT 0,
    coins_required BIGINT NOT NULL DEFAULT 0,
    FOREIGN KEY (rank_required) REFERENCES rank_definitions(rank_id)
);

CREATE TABLE player_vehicle_unlocks (
    uuid VARCHAR(36),
    vehicle_id VARCHAR(64),
    unlocked_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (uuid, vehicle_id),
    FOREIGN KEY (uuid) REFERENCES players(uuid) ON DELETE CASCADE,
    FOREIGN KEY (vehicle_id) REFERENCES vehicle_unlocks(vehicle_id) ON DELETE CASCADE
);

-- ============================================================
-- 5. КИТЫ / РОЛИ (анлоки по рангам)
-- ============================================================
CREATE TABLE kit_unlocks (
    kit_name VARCHAR(32) PRIMARY KEY,
    display_name VARCHAR(64) NOT NULL,
    rank_required INT NOT NULL DEFAULT 1,
    xp_required BIGINT NOT NULL DEFAULT 0,
    description TEXT,
    icon_path VARCHAR(255),
    FOREIGN KEY (rank_required) REFERENCES rank_definitions(rank_id)
);

-- ============================================================
-- 6. ДОСТИЖЕНИЯ
-- ============================================================
CREATE TABLE achievements (
    achievement_id VARCHAR(64) PRIMARY KEY,
    name VARCHAR(64) NOT NULL,
    description TEXT,
    icon_path VARCHAR(255),
    category VARCHAR(32) NOT NULL,  -- COMBAT, TEAMPLAY, VEHICLE, PROGRESSION, SPECIAL
    rarity VARCHAR(16) NOT NULL DEFAULT 'COMMON',
    xp_reward BIGINT NOT NULL DEFAULT 0,
    coins_reward BIGINT NOT NULL DEFAULT 0,
    criteria_type VARCHAR(32) NOT NULL,
    criteria_value BIGINT NOT NULL,
    hidden BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE TABLE player_achievements (
    uuid VARCHAR(36),
    achievement_id VARCHAR(64),
    progress BIGINT NOT NULL DEFAULT 0,
    completed BOOLEAN NOT NULL DEFAULT FALSE,
    completed_at DATETIME,
    PRIMARY KEY (uuid, achievement_id),
    FOREIGN KEY (uuid) REFERENCES players(uuid) ON DELETE CASCADE,
    FOREIGN KEY (achievement_id) REFERENCES achievements(achievement_id) ON DELETE CASCADE
);

-- ============================================================
-- 7. СЕЗОНЫ / БОЕВОЙ ПРОПУСК
-- ============================================================
CREATE TABLE seasons (
    season_id INT PRIMARY KEY AUTO_INCREMENT,
    name VARCHAR(64) NOT NULL,
    start_date DATETIME NOT NULL,
    end_date DATETIME NOT NULL,
    free_rewards JSON,
    premium_rewards JSON,
    is_active BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE TABLE player_season_progress (
    uuid VARCHAR(36),
    season_id INT NOT NULL,
    xp_earned BIGINT NOT NULL DEFAULT 0,
    level INT NOT NULL DEFAULT 1,
    has_premium BOOLEAN NOT NULL DEFAULT FALSE,
    PRIMARY KEY (uuid, season_id),
    FOREIGN KEY (uuid) REFERENCES players(uuid) ON DELETE CASCADE,
    FOREIGN KEY (season_id) REFERENCES seasons(season_id) ON DELETE CASCADE
);

-- ============================================================
-- 8. ИСТОРИЯ МАТЧЕЙ
-- ============================================================
CREATE TABLE match_history (
    match_id BIGINT AUTO_INCREMENT PRIMARY KEY,
    map_name VARCHAR(64) NOT NULL,
    mode VARCHAR(32) NOT NULL DEFAULT 'AAS',
    team_blue_score INT NOT NULL DEFAULT 0,
    team_red_score INT NOT NULL DEFAULT 0,
    winner VARCHAR(16),
    duration_seconds INT NOT NULL DEFAULT 0,
    started_at DATETIME NOT NULL,
    ended_at DATETIME NOT NULL,
    match_key VARCHAR(120) NULL DEFAULT NULL,
    UNIQUE KEY uq_match_history_key (match_key)
);

CREATE TABLE match_players (
    match_id BIGINT NOT NULL,
    uuid VARCHAR(36) NOT NULL,
    team VARCHAR(16) NOT NULL,

    -- Базовое
    kills INT NOT NULL DEFAULT 0,
    deaths INT NOT NULL DEFAULT 0,
    assists INT NOT NULL DEFAULT 0,
    score INT NOT NULL DEFAULT 0,

    -- Детальное
    vehicle_kills INT NOT NULL DEFAULT 0,
    captures INT NOT NULL DEFAULT 0,
    revives INT NOT NULL DEFAULT 0,
    shots_fired INT NOT NULL DEFAULT 0,
    shots_hit INT NOT NULL DEFAULT 0,
    damage_dealt DOUBLE NOT NULL DEFAULT 0,
    healing_done DOUBLE NOT NULL DEFAULT 0,
    supplies_delivered INT NOT NULL DEFAULT 0,
    longest_kill DOUBLE NOT NULL DEFAULT 0,

    -- Мета
    role VARCHAR(32),
    squad_id INT DEFAULT NULL,
    was_squad_leader BOOLEAN DEFAULT FALSE,

    -- Счётчики матча (мод, 03.12; core: MatchPlayerColumns.MATCH). survival_time — мс
    team_kills INT NOT NULL DEFAULT 0,
    best_kill_streak INT NOT NULL DEFAULT 0,
    survival_time BIGINT NOT NULL DEFAULT 0,
    led_squad INT NOT NULL DEFAULT 0,
    build_ticks INT NOT NULL DEFAULT 0,
    logistics_points INT NOT NULL DEFAULT 0,
    fobs_built INT NOT NULL DEFAULT 0,
    rallies_placed INT NOT NULL DEFAULT 0,
    spawns_on INT NOT NULL DEFAULT 0,
    fob_kills INT NOT NULL DEFAULT 0,
    rally_kills INT NOT NULL DEFAULT 0,
    defends INT NOT NULL DEFAULT 0,
    transports INT NOT NULL DEFAULT 0,
    vehicle_assists INT NOT NULL DEFAULT 0,

    PRIMARY KEY (match_id, uuid),
    FOREIGN KEY (match_id) REFERENCES match_history(match_id) ON DELETE CASCADE,
    FOREIGN KEY (uuid) REFERENCES players(uuid) ON DELETE CASCADE
);

-- ============================================================
-- 9. БОЕВОЙ ЛОГ (каждое убийство)
-- ============================================================
CREATE TABLE combat_log (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    match_id BIGINT NOT NULL,
    killer_uuid VARCHAR(36),
    victim_uuid VARCHAR(36),
    weapon VARCHAR(64),
    damage_type VARCHAR(32) NOT NULL DEFAULT 'BULLET',
    distance DOUBLE NOT NULL DEFAULT 0,
    is_headshot BOOLEAN NOT NULL DEFAULT FALSE,
    is_teamkill BOOLEAN NOT NULL DEFAULT FALSE,
    timestamp DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    FOREIGN KEY (match_id) REFERENCES match_history(match_id) ON DELETE CASCADE
);

-- ============================================================
-- 10. СКИНЫ / КОСМЕТИКА
-- ============================================================
CREATE TABLE player_cosmetics (
    item_uuid VARCHAR(36) PRIMARY KEY,
    player_uuid VARCHAR(36) NOT NULL,
    skin_id VARCHAR(64) NOT NULL,
    slot_type VARCHAR(32) NOT NULL,  -- KNIFE, PRIMARY, SECONDARY, UNIFORM, EFFECT, VOICE, ANIMATION, PATCH
    rarity VARCHAR(16) NOT NULL DEFAULT 'COMMON',
    obtained_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    source VARCHAR(32) NOT NULL,  -- SHOP, DROP, DONATE, ACHIEVEMENT, SEASON, BATTLEPASS
    tradeable BOOLEAN NOT NULL DEFAULT TRUE,
    deletable BOOLEAN NOT NULL DEFAULT TRUE,
    -- экземпляр предмета кейса (docs/SKINS_CASES_PLAN.md): номер «#N», износ 0..999, узор 0..999, счётчик убийств,
    -- гравировка, из какого кейса; распылённое не удаляется — salvaged_at
    serial INT DEFAULT NULL,
    wear INT DEFAULT NULL,
    pattern INT DEFAULT NULL,
    kills INT NOT NULL DEFAULT 0,
    nametag VARCHAR(24) DEFAULT NULL,
    origin_case VARCHAR(64) DEFAULT NULL,
    salvaged_at DATETIME DEFAULT NULL,
    FOREIGN KEY (player_uuid) REFERENCES players(uuid) ON DELETE CASCADE
);

CREATE TABLE player_equipment (
    uuid VARCHAR(36) NOT NULL,
    slot_type VARCHAR(32) NOT NULL,
    role VARCHAR(96) NOT NULL DEFAULT 'ALL',  -- скин ствола: role = GunId TaCZ
    item_uuid VARCHAR(36) NOT NULL,
    PRIMARY KEY (uuid, slot_type, role),
    FOREIGN KEY (uuid) REFERENCES players(uuid) ON DELETE CASCADE,
    FOREIGN KEY (item_uuid) REFERENCES player_cosmetics(item_uuid) ON DELETE CASCADE
);

CREATE TABLE shop_items (
    skin_id VARCHAR(64) PRIMARY KEY,
    name VARCHAR(64) NOT NULL,
    description TEXT,
    slot_type VARCHAR(32) NOT NULL,
    rarity VARCHAR(16) NOT NULL DEFAULT 'COMMON',
    price_coins INT NOT NULL DEFAULT 0,
    price_real DECIMAL(10,2),
    model_path VARCHAR(255),
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- Мастерство ролей (этап 8 беты): накопительно подъёмы, подвоз (единицы снабжения в свой ФОБ), победы отряда
-- под командованием игрока — пороги титулов и нашивок в CosmeticRules (pwp-logic). Пишет core при записи матча.
CREATE TABLE player_mastery (
    uuid VARCHAR(36) PRIMARY KEY,
    revives INT NOT NULL DEFAULT 0,
    supplies INT NOT NULL DEFAULT 0,
    squad_wins INT NOT NULL DEFAULT 0,
    updated_at BIGINT NOT NULL DEFAULT 0,
    FOREIGN KEY (uuid) REFERENCES players(uuid) ON DELETE CASCADE
);

-- открытия кейсов: аудит и идемпотентность (повтор request_id — тот же результат без второго списания)
CREATE TABLE case_openings (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    request_id VARCHAR(36) NOT NULL,
    uuid VARCHAR(36) NOT NULL,
    case_id VARCHAR(64) NOT NULL,
    price INT NOT NULL,
    skin_id VARCHAR(64) NOT NULL,
    grade VARCHAR(16) NOT NULL,
    item_uuid VARCHAR(36) NOT NULL,
    roll DOUBLE NOT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uq_case_openings_request (request_id),
    INDEX idx_case_openings_uuid (uuid),
    INDEX idx_case_openings_grade (grade, created_at),
    FOREIGN KEY (uuid) REFERENCES players(uuid) ON DELETE CASCADE
);

-- порядковые номера экземпляров скина («#12»)
CREATE TABLE skin_serials (
    skin_id VARCHAR(64) PRIMARY KEY,
    next_serial INT NOT NULL DEFAULT 0
);

-- повтор с тем же Idempotency-Key отдаёт сохранённый ответ (api/Idempotency): награды матча не задваиваются
CREATE TABLE api_idempotency (
    idem_key VARCHAR(200) PRIMARY KEY,
    status INT NOT NULL,
    body MEDIUMTEXT NOT NULL,
    created_at BIGINT NOT NULL,
    INDEX idx_idem_created (created_at)
);

-- ============================================================
-- 11. ОПРЕДЕЛЕНИЯ СКИНОВ (мастер-список всех скинов)
-- ============================================================
CREATE TABLE skin_definitions (
    skin_id VARCHAR(64) PRIMARY KEY,
    name VARCHAR(64) NOT NULL,
    description TEXT,
    slot_type VARCHAR(32) NOT NULL,  -- KNIFE, PRIMARY, SECONDARY, MELEE, UNIFORM, EFFECT
    weapon_tag VARCHAR(96) NOT NULL DEFAULT 'any',  -- скин ствола: GunId TaCZ ("cib:ak74"); старые: "m4", "any"
    rarity VARCHAR(16) NOT NULL DEFAULT 'COMMON',
    model_path VARCHAR(255),
    image_url VARCHAR(255),
    price INT NOT NULL DEFAULT 0,  -- цена в магазине; без неё не загружался seed_skins.sql
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- ============================================================
-- 12. КЕЙСЫ (определения)
-- ============================================================
CREATE TABLE case_definitions (
    case_id VARCHAR(64) PRIMARY KEY,
    name VARCHAR(64) NOT NULL,
    description TEXT,
    price_coins INT NOT NULL DEFAULT 0,
    icon_path VARCHAR(255),
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE case_loot (
    case_id VARCHAR(64),
    skin_id VARCHAR(64),
    weight INT NOT NULL DEFAULT 100,  -- вес выпадения (чем выше, тем чаще)
    is_guaranteed BOOLEAN NOT NULL DEFAULT FALSE,
    PRIMARY KEY (case_id, skin_id),
    FOREIGN KEY (case_id) REFERENCES case_definitions(case_id) ON DELETE CASCADE,
    FOREIGN KEY (skin_id) REFERENCES skin_definitions(skin_id) ON DELETE CASCADE
);

-- ============================================================
-- 13. КОНФИГ НАГРАД (XP/монеты/очки за действия)
-- ============================================================
CREATE TABLE reward_config (
    action VARCHAR(32) PRIMARY KEY,
    xp_reward BIGINT NOT NULL DEFAULT 0,
    coins_reward BIGINT NOT NULL DEFAULT 0,
    score_reward INT NOT NULL DEFAULT 0
);

-- Начальные значения наград (можно менять без перекомпиляции)
INSERT INTO reward_config (action, xp_reward, coins_reward, score_reward) VALUES
('KILL', 50, 10, 100),
('ASSIST', 25, 5, 25),
('VEHICLE_KILL', 150, 30, 150),
('CAPTURE', 100, 25, 200),
('REVIVE', 75, 15, 75),
('WIN', 200, 50, 0),
('LOSS', 100, 20, 0),
('TIME_MINUTE', 10, 0, 0),
('HEADSHOT', 25, 5, 50);

-- ============================================================
-- 14. ЛОГИРОВАНИЕ / ДОНАТ
-- ============================================================
CREATE TABLE operation_logs (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    uuid VARCHAR(36) NOT NULL,
    operation_type VARCHAR(32) NOT NULL,  -- XP_ADD, COINS_ADD, COINS_SPEND, ITEM_GRANT, DONATE, ACHIEVEMENT, RANK_UP
    amount BIGINT DEFAULT 0,
    details JSON,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    FOREIGN KEY (uuid) REFERENCES players(uuid) ON DELETE CASCADE
);

CREATE TABLE donation_transactions (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    uuid VARCHAR(36) NOT NULL,
    item_id VARCHAR(64) NOT NULL,
    amount DECIMAL(10,2) NOT NULL,
    currency VARCHAR(8) NOT NULL DEFAULT 'RUB',
    payment_id VARCHAR(128) UNIQUE,  -- номер платежа: повтор вебхука не зачислит дважды
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING',  -- PENDING, COMPLETED, FAILED, REFUNDED
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    completed_at DATETIME,
    FOREIGN KEY (uuid) REFERENCES players(uuid) ON DELETE CASCADE
);

-- ============================================================
-- 12. API КЛЮЧИ
-- ============================================================
CREATE TABLE api_keys (
    id INT AUTO_INCREMENT PRIMARY KEY,
    key_value VARCHAR(64) NOT NULL UNIQUE,
    name VARCHAR(64) NOT NULL,
    permission_level VARCHAR(16) NOT NULL DEFAULT 'SERVER',  -- SERVER, WEBSITE, ADMIN
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- ============================================================
-- ИНДЕКСЫ
-- ============================================================
CREATE INDEX idx_player_stats_uuid ON player_stats(uuid);
CREATE INDEX idx_player_cosmetics_player ON player_cosmetics(player_uuid);
CREATE INDEX idx_player_equipment_player ON player_equipment(uuid);
CREATE INDEX idx_match_players_match ON match_players(match_id);
CREATE INDEX idx_match_players_uuid ON match_players(uuid);
CREATE INDEX idx_operation_logs_uuid ON operation_logs(uuid);
CREATE INDEX idx_operation_logs_type ON operation_logs(operation_type);
CREATE INDEX idx_operation_logs_created ON operation_logs(created_at);
CREATE INDEX idx_donation_uuid ON donation_transactions(uuid);
CREATE INDEX idx_donation_status ON donation_transactions(status);
CREATE INDEX idx_combat_log_match ON combat_log(match_id);
CREATE INDEX idx_combat_log_killer ON combat_log(killer_uuid);
CREATE INDEX idx_combat_log_victim ON combat_log(victim_uuid);
CREATE INDEX idx_player_achievements_completed ON player_achievements(uuid, completed);
CREATE INDEX idx_player_ranks_player ON player_ranks(uuid);
CREATE INDEX idx_player_season ON player_season_progress(uuid, season_id);

-- ============================================================
-- 9. IP ВЕРИФИКАЦИЯ
-- ============================================================
CREATE TABLE ip_confirmations (
    id INT AUTO_INCREMENT PRIMARY KEY,
    player_uuid VARCHAR(36) NOT NULL,
    new_ip VARCHAR(45) NOT NULL,
    status ENUM('pending','allowed','denied') NOT NULL DEFAULT 'pending',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    responded_at DATETIME NULL,
    FOREIGN KEY (player_uuid) REFERENCES players(uuid) ON DELETE CASCADE
);

CREATE TABLE ip_blocks (
    id INT AUTO_INCREMENT PRIMARY KEY,
    ip VARCHAR(45) NOT NULL,
    blocked_until DATETIME NOT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_ip_conf_player ON ip_confirmations(player_uuid, status);
CREATE INDEX idx_ip_blocks_ip ON ip_blocks(ip, blocked_until);

-- ============================================================
-- 10. КЛАНЫ (docs/SOCIAL_PLAN.md, ClanRepository)
-- ============================================================

CREATE TABLE IF NOT EXISTS clans (
    id            BIGINT       AUTO_INCREMENT PRIMARY KEY,
    tag           VARCHAR(5)   NOT NULL,
    tag_key       VARCHAR(5)   NULL,
    name          VARCHAR(24)  NOT NULL,
    description   VARCHAR(200) NOT NULL DEFAULT '',
    leader_uuid   VARCHAR(36)  NOT NULL,
    recruiting    TINYINT      NOT NULL DEFAULT 1,
    created_at    BIGINT       NOT NULL,
    renamed_at    BIGINT       NOT NULL DEFAULT 0,
    pending_tag   VARCHAR(5)   NOT NULL DEFAULT '',
    pending_name  VARCHAR(24)  NOT NULL DEFAULT '',
    pending_at    BIGINT       NOT NULL DEFAULT 0,
    disbanded     TINYINT      NOT NULL DEFAULT 0,
    UNIQUE KEY uq_clans_tag_key (tag_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS clan_members (
    uuid       VARCHAR(36) PRIMARY KEY,
    clan_id    BIGINT      NOT NULL,
    role       VARCHAR(8)  NOT NULL DEFAULT 'MEMBER',
    joined_at  BIGINT      NOT NULL,
    INDEX idx_clan_members_clan (clan_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS clan_requests (
    id          BIGINT      AUTO_INCREMENT PRIMARY KEY,
    clan_id     BIGINT      NOT NULL,
    uuid        VARCHAR(36) NOT NULL,
    kind        VARCHAR(8)  NOT NULL,
    by_uuid     VARCHAR(36) NOT NULL,
    created_at  BIGINT      NOT NULL,
    UNIQUE KEY uq_clan_requests (clan_id, uuid),
    INDEX idx_clan_requests_uuid (uuid)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS clan_cooldowns (
    uuid     VARCHAR(36) PRIMARY KEY,
    left_at  BIGINT      NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS clan_points (
    id          BIGINT       AUTO_INCREMENT PRIMARY KEY,
    clan_id     BIGINT       NOT NULL,
    points      INT          NOT NULL,
    reason      VARCHAR(12)  NOT NULL,
    ref         VARCHAR(32)  NOT NULL DEFAULT '',
    created_at  BIGINT       NOT NULL,
    UNIQUE KEY uq_clan_points_ref (clan_id, reason, ref),
    INDEX idx_clan_points_time (clan_id, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS clan_chat (
    id          BIGINT        AUTO_INCREMENT PRIMARY KEY,
    clan_id     BIGINT        NOT NULL,
    uuid        VARCHAR(36)   NOT NULL,
    name        VARCHAR(16)   NOT NULL,
    text        VARCHAR(200)  NOT NULL,
    created_at  BIGINT        NOT NULL,
    INDEX idx_clan_chat (clan_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS clan_history (
    id          BIGINT       AUTO_INCREMENT PRIMARY KEY,
    clan_id     BIGINT       NOT NULL,
    kind        VARCHAR(24)  NOT NULL,
    actor       VARCHAR(32)  NOT NULL DEFAULT '',
    target      VARCHAR(32)  NOT NULL DEFAULT '',
    created_at  BIGINT       NOT NULL,
    INDEX idx_clan_history (clan_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ============================================================
-- 11. ТУРНИРЫ (docs/SOCIAL_PLAN.md, TournamentRepository)
-- ============================================================

CREATE TABLE IF NOT EXISTS tournaments (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    title VARCHAR(48) NOT NULL,
    description VARCHAR(300) NOT NULL DEFAULT '',
    format VARCHAR(8) NOT NULL DEFAULT 'single',
    kind VARCHAR(8) NOT NULL DEFAULT 'clan',
    team_size INT NOT NULL DEFAULT 5,
    max_teams INT NOT NULL DEFAULT 16,
    map_name VARCHAR(48) NOT NULL DEFAULT '',
    mode VARCHAR(16) NOT NULL DEFAULT 'micro',
    starts_at BIGINT NOT NULL DEFAULT 0,
    status VARCHAR(12) NOT NULL DEFAULT 'DRAFT',
    seeds VARCHAR(1024) NOT NULL DEFAULT '',
    created_by VARCHAR(32) NOT NULL DEFAULT '',
    created_at BIGINT NOT NULL,
    updated_at BIGINT NOT NULL,
    INDEX idx_tournaments_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS tournament_teams (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    tournament_id BIGINT NOT NULL,
    name VARCHAR(24) NOT NULL,
    clan_id BIGINT NOT NULL DEFAULT 0,
    captain_uuid VARCHAR(36) NOT NULL,
    code VARCHAR(8) NOT NULL DEFAULT '',
    created_at BIGINT NOT NULL,
    UNIQUE KEY uq_tournament_team_name (tournament_id, name),
    INDEX idx_tournament_teams (tournament_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS tournament_roster (
    tournament_id BIGINT NOT NULL,
    team_id BIGINT NOT NULL,
    uuid VARCHAR(36) NOT NULL,
    joined_at BIGINT NOT NULL,
    PRIMARY KEY (tournament_id, uuid),
    INDEX idx_tournament_roster_team (team_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS tournament_results (
    tournament_id BIGINT NOT NULL,
    match_idx INT NOT NULL,
    state VARCHAR(8) NOT NULL,
    winner BIGINT NOT NULL DEFAULT 0,
    server VARCHAR(64) NOT NULL DEFAULT '',
    by_name VARCHAR(32) NOT NULL DEFAULT '',
    updated_at BIGINT NOT NULL,
    PRIMARY KEY (tournament_id, match_idx)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS tournament_events (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    tournament_id BIGINT NOT NULL,
    kind VARCHAR(16) NOT NULL,
    text VARCHAR(200) NOT NULL DEFAULT '',
    created_at BIGINT NOT NULL,
    INDEX idx_tournament_events (tournament_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ============================================================
-- 12. СООБЩЕСТВО: друзья, ЛС, настройки, задания/Discord/вызовы кланов (docs/SOCIAL_PLAN.md §6)
-- ============================================================
CREATE TABLE IF NOT EXISTS social_config (
    k VARCHAR(64) PRIMARY KEY,
    v INT NOT NULL,
    updated_by VARCHAR(32) NOT NULL DEFAULT '',
    updated_at BIGINT NOT NULL
);

CREATE TABLE IF NOT EXISTS friend_pairs (
    uuid_a VARCHAR(36) NOT NULL,
    uuid_b VARCHAR(36) NOT NULL,
    since BIGINT NOT NULL,
    PRIMARY KEY (uuid_a, uuid_b),
    INDEX idx_friend_pairs_b (uuid_b)
);

CREATE TABLE IF NOT EXISTS friend_requests (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    from_uuid VARCHAR(36) NOT NULL,
    to_uuid VARCHAR(36) NOT NULL,
    created_at BIGINT NOT NULL,
    UNIQUE KEY uq_friend_requests (from_uuid, to_uuid),
    INDEX idx_friend_requests_to (to_uuid)
);

CREATE TABLE IF NOT EXISTS player_blocks (
    uuid VARCHAR(36) NOT NULL,
    blocked_uuid VARCHAR(36) NOT NULL,
    created_at BIGINT NOT NULL,
    PRIMARY KEY (uuid, blocked_uuid),
    INDEX idx_player_blocks_blocked (blocked_uuid)
);

CREATE TABLE IF NOT EXISTS direct_messages (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    from_uuid VARCHAR(36) NOT NULL,
    to_uuid VARCHAR(36) NOT NULL,
    from_name VARCHAR(16) NOT NULL,
    text VARCHAR(200) NOT NULL,
    created_at BIGINT NOT NULL,
    INDEX idx_dm_to (to_uuid, id),
    INDEX idx_dm_pair (from_uuid, to_uuid, id)
);

CREATE TABLE IF NOT EXISTS clan_quest_progress (
    clan_id BIGINT NOT NULL,
    week VARCHAR(10) NOT NULL,
    kind VARCHAR(16) NOT NULL,
    progress INT NOT NULL DEFAULT 0,
    done_at BIGINT NOT NULL DEFAULT 0,
    PRIMARY KEY (clan_id, week, kind)
);

CREATE TABLE IF NOT EXISTS clan_discord (
    clan_id BIGINT PRIMARY KEY,
    guild_id VARCHAR(25) NOT NULL,
    channel_id VARCHAR(25) NOT NULL,
    linked_by VARCHAR(36) NOT NULL,
    linked_at BIGINT NOT NULL,
    UNIQUE KEY uq_clan_discord_channel (channel_id)
);

CREATE TABLE IF NOT EXISTS clan_challenges (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    from_clan BIGINT NOT NULL,
    to_clan BIGINT NOT NULL,
    team_size INT NOT NULL DEFAULT 5,
    status VARCHAR(10) NOT NULL DEFAULT 'PENDING',
    tournament_id BIGINT NOT NULL DEFAULT 0,
    created_by VARCHAR(36) NOT NULL,
    created_at BIGINT NOT NULL,
    decided_at BIGINT NOT NULL DEFAULT 0,
    INDEX idx_clan_challenges_from (from_clan, status),
    INDEX idx_clan_challenges_to (to_clan, status),
    INDEX idx_clan_challenges_t (tournament_id)
);

-- новые колонки старых таблиц (повтор даст «Duplicate column» — это нормально)
ALTER TABLE clans ADD COLUMN xp BIGINT NOT NULL DEFAULT 0;
ALTER TABLE clans ADD COLUMN elo INT NOT NULL DEFAULT 1000;
ALTER TABLE clans ADD COLUMN tag_color INT NOT NULL DEFAULT 0;
ALTER TABLE clan_history ADD COLUMN detail VARCHAR(64) NOT NULL DEFAULT '';
ALTER TABLE clan_history MODIFY COLUMN kind VARCHAR(24) NOT NULL;
ALTER TABLE clan_chat ADD COLUMN source VARCHAR(8) NOT NULL DEFAULT '';

-- управление кланом (docs/CLAN_ROLES_PLAN.md): то же, что sql/migration_add_clan_roles.sql
CREATE TABLE IF NOT EXISTS clan_mutes (
    clan_id BIGINT NOT NULL,
    uuid VARCHAR(36) NOT NULL,
    until_at BIGINT NOT NULL,
    by_name VARCHAR(32) NOT NULL DEFAULT '',
    created_at BIGINT NOT NULL,
    PRIMARY KEY (clan_id, uuid)
);
ALTER TABLE clans ADD COLUMN motd VARCHAR(200) NOT NULL DEFAULT '';
ALTER TABLE clans ADD COLUMN motd_by VARCHAR(32) NOT NULL DEFAULT '';
ALTER TABLE clans ADD COLUMN motd_at BIGINT NOT NULL DEFAULT 0;
ALTER TABLE clans ADD COLUMN join_policy TINYINT NOT NULL DEFAULT -1;
ALTER TABLE clans ADD COLUMN min_join_level INT NOT NULL DEFAULT 1;
ALTER TABLE clans ADD COLUMN frozen TINYINT NOT NULL DEFAULT 0;
ALTER TABLE clans ADD COLUMN frozen_reason VARCHAR(64) NOT NULL DEFAULT '';
ALTER TABLE clans ADD COLUMN frozen_at BIGINT NOT NULL DEFAULT 0;
ALTER TABLE clans ADD COLUMN leader_warned_at BIGINT NOT NULL DEFAULT 0;
ALTER TABLE clan_requests ADD COLUMN message VARCHAR(80) NOT NULL DEFAULT '';

-- вид клана (docs/CLAN_PARTY_STYLE_PLAN.md §4): то же, что sql/migration_add_clan_look.sql
ALTER TABLE clans ADD COLUMN tag_style VARCHAR(40) NOT NULL DEFAULT '';
ALTER TABLE clans ADD COLUMN emblem VARCHAR(40) NOT NULL DEFAULT '';

-- приватность игрока и клана (pwp-logic Privacy): то же, что sql/migration_add_privacy.sql
CREATE TABLE IF NOT EXISTS player_privacy (
    uuid VARCHAR(36) PRIMARY KEY,
    settings VARCHAR(160) NOT NULL,
    updated_at BIGINT NOT NULL
);
ALTER TABLE clans ADD COLUMN roster_privacy TINYINT NOT NULL DEFAULT 0;
