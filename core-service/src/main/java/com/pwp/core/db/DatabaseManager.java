package com.pwp.core.db;

import com.pwp.core.CoreApplication;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;

public class DatabaseManager {

    private static final Logger log = LoggerFactory.getLogger(DatabaseManager.class);
    private static HikariDataSource dataSource;

    public static void init(CoreApplication.DatabaseConfig cfg) {
        HikariConfig hikari = new HikariConfig();
        hikari.setJdbcUrl("jdbc:mysql://" + cfg.host + ":" + cfg.port + "/" + cfg.name
                + "?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC");
        hikari.setUsername(cfg.user);
        hikari.setPassword(cfg.password);
        hikari.setMaximumPoolSize(cfg.poolSize);
        hikari.setMaxLifetime(cfg.maxLifetimeMs);
        hikari.setMinimumIdle(2);
        hikari.setConnectionTimeout(5000);
        // JDBC4-драйвер MySQL проверяет соединение сам (isValid) — тестовый запрос был лишним походом в БД
        // кэш prepared statements на соединении + серверная подготовка: повторные запросы без перепарсинга SQL
        hikari.addDataSourceProperty("cachePrepStmts", "true");
        hikari.addDataSourceProperty("prepStmtCacheSize", "250");
        hikari.addDataSourceProperty("prepStmtCacheSqlLimit", "2048");
        hikari.addDataSourceProperty("useServerPrepStmts", "true");
        hikari.addDataSourceProperty("rewriteBatchedStatements", "true");
        hikari.setPoolName("PWP-Core-Pool");
        // соединение, которое держат дольше 30 с, — почти наверняка утечка (не вернули в пул): Hikari пишет в лог
        // стек того, кто его взял; без этого потерянные слоты видно только по зависанию на getConnection
        hikari.setLeakDetectionThreshold(30_000);

        dataSource = new HikariDataSource(hikari);
        log.info("Database pool initialized: {}:{}/{}", cfg.host, cfg.port, cfg.name);

        createTables();
        if (!SCHEMA_PROBLEMS.isEmpty()) {
            // раньше такие ошибки уходили в warn и core молча работал на неполной схеме
            log.error("Схема БД неполная: не применено миграций — {} (список — GET /api/v1/admin/schema): {}",
                    SCHEMA_PROBLEMS.size(), SCHEMA_PROBLEMS);
        }
    }

    /** Миграции, упавшие не по «уже есть» (таблица/колонка/ключ): схема неполная, смотреть лог. */
    private static final java.util.List<String> SCHEMA_PROBLEMS = new java.util.concurrent.CopyOnWriteArrayList<>();

    public static java.util.List<String> schemaProblems() {
        return java.util.List.copyOf(SCHEMA_PROBLEMS);
    }

    private static void createTables() {
        String[] tables = {
            "CREATE TABLE IF NOT EXISTS players ("
            + "uuid VARCHAR(36) PRIMARY KEY, nickname VARCHAR(64) NOT NULL,"
            + "login VARCHAR(32) UNIQUE, email VARCHAR(255) UNIQUE,"
            + "password_hash VARCHAR(255),"
            // не UNIQUE: владелец/админ держит на своём Telegram и альт (TelegramShare); игрокам 1 к 1 проверяет core
            + "telegram_id BIGINT,"
            + "hwid VARCHAR(255) DEFAULT NULL,"
            + "privacy_policy_accepted BOOLEAN NOT NULL DEFAULT FALSE,"
            + "launcher_2fa_enabled BOOLEAN NOT NULL DEFAULT FALSE,"
            + "first_join DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,"
            + "last_join DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,"
            + "last_ip VARCHAR(45) DEFAULT NULL,"
            + "donate_tier VARCHAR(32) DEFAULT NULL,"
            + "role VARCHAR(32) DEFAULT 'user',"
            + "is_banned BOOLEAN NOT NULL DEFAULT FALSE,"
            + "ban_reason TEXT DEFAULT NULL)",

            "CREATE TABLE IF NOT EXISTS player_stats ("
            + "uuid VARCHAR(36) PRIMARY KEY,"
            + "kills INT NOT NULL DEFAULT 0, deaths INT NOT NULL DEFAULT 0,"
            + "assists INT NOT NULL DEFAULT 0,"
            + "wins INT NOT NULL DEFAULT 0, losses INT NOT NULL DEFAULT 0,"
            + "playtime_seconds BIGINT NOT NULL DEFAULT 0,"
            + "shots_fired INT NOT NULL DEFAULT 0, shots_hit INT NOT NULL DEFAULT 0,"
            + "revives INT NOT NULL DEFAULT 0,"
            + "vehicle_kills INT NOT NULL DEFAULT 0,"
            + "captures INT NOT NULL DEFAULT 0,"
            + "damage_dealt DOUBLE NOT NULL DEFAULT 0,"
            + "healing_done DOUBLE NOT NULL DEFAULT 0,"
            + "supplies_delivered INT NOT NULL DEFAULT 0,"
            + "longest_kill DOUBLE NOT NULL DEFAULT 0,"
            + "best_kill_streak INT NOT NULL DEFAULT 0,"
            + "matches_played INT NOT NULL DEFAULT 0,"
            + "vehicles_destroyed INT NOT NULL DEFAULT 0,"
            + "air_vehicles_destroyed INT NOT NULL DEFAULT 0,"
            + "team_kills INT NOT NULL DEFAULT 0,"
            + "current_win_streak INT NOT NULL DEFAULT 0,"
            + "best_win_streak INT NOT NULL DEFAULT 0,"
            + "survival_time BIGINT NOT NULL DEFAULT 0,"
            + "headshots INT NOT NULL DEFAULT 0,"
            + "FOREIGN KEY (uuid) REFERENCES players(uuid) ON DELETE CASCADE)",

            "CREATE TABLE IF NOT EXISTS player_currency ("
            + "uuid VARCHAR(36) PRIMARY KEY,"
            + "coins BIGINT NOT NULL DEFAULT 0,"
            + "total_earned BIGINT NOT NULL DEFAULT 0,"
            + "total_spent BIGINT NOT NULL DEFAULT 0,"
            + "FOREIGN KEY (uuid) REFERENCES players(uuid) ON DELETE CASCADE)",

            "CREATE TABLE IF NOT EXISTS player_xp ("
            + "uuid VARCHAR(36) PRIMARY KEY,"
            + "xp BIGINT NOT NULL DEFAULT 0,"
            + "level INT NOT NULL DEFAULT 1,"
            + "prestige INT NOT NULL DEFAULT 0,"
            + "FOREIGN KEY (uuid) REFERENCES players(uuid) ON DELETE CASCADE)",

            // ключ — match_id, как в sql/schema.sql; старые БД с колонкой id читает MatchHistorySchema
            "CREATE TABLE IF NOT EXISTS match_history ("
            + "match_id BIGINT AUTO_INCREMENT PRIMARY KEY,"
            + "map_name VARCHAR(64) NOT NULL,"
            + "mode VARCHAR(32) NOT NULL,"
            + "team_blue_score INT NOT NULL DEFAULT 0,"
            + "team_red_score INT NOT NULL DEFAULT 0,"
            + "winner VARCHAR(16) NOT NULL,"
            + "duration_seconds INT NOT NULL DEFAULT 0,"
            + "started_at VARCHAR(32),"
            + "ended_at VARCHAR(32))",

            "CREATE TABLE IF NOT EXISTS match_players ("
            + "id BIGINT AUTO_INCREMENT PRIMARY KEY,"
            + "match_id BIGINT NOT NULL,"
            + "uuid VARCHAR(36) NOT NULL,"
            + "team VARCHAR(16) NOT NULL,"
            + "kills INT NOT NULL DEFAULT 0,"
            + "deaths INT NOT NULL DEFAULT 0,"
            + "assists INT NOT NULL DEFAULT 0,"
            + "score INT NOT NULL DEFAULT 0,"
            + "vehicle_kills INT NOT NULL DEFAULT 0,"
            + "captures INT NOT NULL DEFAULT 0,"
            + "revives INT NOT NULL DEFAULT 0,"
            + "shots_fired INT NOT NULL DEFAULT 0,"
            + "shots_hit INT NOT NULL DEFAULT 0,"
            + "damage_dealt DOUBLE NOT NULL DEFAULT 0,"
            + "healing_done DOUBLE NOT NULL DEFAULT 0,"
            + "supplies_delivered INT NOT NULL DEFAULT 0,"
            + "longest_kill DOUBLE NOT NULL DEFAULT 0,"
            + "role VARCHAR(32) DEFAULT '',"
            + "squad_id INT NOT NULL DEFAULT 0,"
            + "was_squad_leader BOOLEAN NOT NULL DEFAULT FALSE,"
            + "vehicles_destroyed INT NOT NULL DEFAULT 0,"
            + "air_vehicles_destroyed INT NOT NULL DEFAULT 0,"
            + "headshots INT NOT NULL DEFAULT 0,"
            + "FOREIGN KEY (match_id) REFERENCES match_history(match_id) ON DELETE CASCADE)",

            "CREATE TABLE IF NOT EXISTS skin_definitions ("
            + "skin_id VARCHAR(64) PRIMARY KEY, name VARCHAR(64) NOT NULL, description TEXT, "
            + "slot_type VARCHAR(32) NOT NULL, weapon_tag VARCHAR(96) NOT NULL DEFAULT 'any', "
            + "rarity VARCHAR(16) NOT NULL DEFAULT 'COMMON', model_path VARCHAR(255), image_url VARCHAR(255), "
            + "price INT NOT NULL DEFAULT 0, "
            + "enabled BOOLEAN NOT NULL DEFAULT TRUE, created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP)",

            "CREATE TABLE IF NOT EXISTS case_definitions ("
            + "case_id VARCHAR(64) PRIMARY KEY, name VARCHAR(64) NOT NULL, description TEXT, "
            + "price_coins INT NOT NULL DEFAULT 0, icon_path VARCHAR(255), "
            + "enabled BOOLEAN NOT NULL DEFAULT TRUE, created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP)",

            "CREATE TABLE IF NOT EXISTS case_loot ("
            + "case_id VARCHAR(64), skin_id VARCHAR(64), weight INT NOT NULL DEFAULT 100, "
            + "is_guaranteed BOOLEAN NOT NULL DEFAULT FALSE, "
            + "PRIMARY KEY (case_id, skin_id), "
            + "FOREIGN KEY (case_id) REFERENCES case_definitions(case_id) ON DELETE CASCADE, "
            + "FOREIGN KEY (skin_id) REFERENCES skin_definitions(skin_id) ON DELETE CASCADE)",

            "CREATE TABLE IF NOT EXISTS reward_config ("
            + "action VARCHAR(32) PRIMARY KEY, xp_reward BIGINT NOT NULL DEFAULT 0, "
            + "coins_reward BIGINT NOT NULL DEFAULT 0, score_reward INT NOT NULL DEFAULT 0)",

            "CREATE TABLE IF NOT EXISTS kit_definitions ("
            + "faction VARCHAR(32) NOT NULL, kit_name VARCHAR(32) NOT NULL, "
            + "category VARCHAR(32) NOT NULL DEFAULT 'INFANTRY', "
            + "description TEXT, "
            + "leader_only BOOLEAN NOT NULL DEFAULT FALSE, "
            + "max_per_team INT NOT NULL DEFAULT -1, "
            + "max_per_squad INT NOT NULL DEFAULT -1, "
            + "min_squad_players INT NOT NULL DEFAULT 0, "
            + "items JSON NOT NULL, slot_skins JSON, "
            + "PRIMARY KEY (faction, kit_name))",

            // пати (волна 3Б): одна книга на игру, лаунчер и сайт — снимок PartyBook в JSON (PartyHub)
            "CREATE TABLE IF NOT EXISTS party_state (id INT PRIMARY KEY, data MEDIUMTEXT NOT NULL, updated_at BIGINT NOT NULL)",

            // мут чата (волна 3): общий на все серверы, until_ms 0 — навсегда; серверы узнают опросом ban-check
            "CREATE TABLE IF NOT EXISTS chat_mutes ("
            + "uuid VARCHAR(36) PRIMARY KEY, "
            + "until_ms BIGINT NOT NULL, "
            + "reason VARCHAR(256) NOT NULL DEFAULT '', "
            + "muted_by VARCHAR(36) NOT NULL DEFAULT '', "
            + "created_at BIGINT NOT NULL)",

            "CREATE TABLE IF NOT EXISTS voice_mutes ("
            + "uuid VARCHAR(36) PRIMARY KEY, "
            + "muted_by_uuid VARCHAR(36) NOT NULL, "
            + "muted_by_nickname VARCHAR(64) NOT NULL, "
            + "reason VARCHAR(256) DEFAULT '', "
            + "muted_at BIGINT NOT NULL, "
            + "expires_at BIGINT NOT NULL DEFAULT 0, "
            + "FOREIGN KEY (uuid) REFERENCES players(uuid) ON DELETE CASCADE)",

            "CREATE TABLE IF NOT EXISTS ip_confirmations ("
            + "id INT AUTO_INCREMENT PRIMARY KEY, "
            + "player_uuid VARCHAR(36) NOT NULL, "
            + "new_ip VARCHAR(45) NOT NULL, "
            + "status ENUM('pending','allow','deny') NOT NULL DEFAULT 'pending', "
            + "created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP, "
            + "responded_at DATETIME NULL, "
            + "FOREIGN KEY (player_uuid) REFERENCES players(uuid) ON DELETE CASCADE)",

            "CREATE TABLE IF NOT EXISTS ip_blocks ("
            + "id INT AUTO_INCREMENT PRIMARY KEY, "
            + "ip VARCHAR(45) NOT NULL, "
            + "blocked_until DATETIME NOT NULL, "
            + "created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP)",

            "CREATE TABLE IF NOT EXISTS hwid_bans ("
            + "hwid VARCHAR(255) PRIMARY KEY, "
            + "reason VARCHAR(256), "
            + "banned_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP)",

            "CREATE TABLE IF NOT EXISTS player_owned_skins ("
            + "uuid VARCHAR(36) NOT NULL, skin_id VARCHAR(64) NOT NULL, "
            + "PRIMARY KEY (uuid, skin_id), "
            + "FOREIGN KEY (uuid) REFERENCES players(uuid) ON DELETE CASCADE, "
            + "FOREIGN KEY (skin_id) REFERENCES skin_definitions(skin_id) ON DELETE CASCADE)",

            "CREATE TABLE IF NOT EXISTS player_equipped_skins ("
            + "uuid VARCHAR(36) NOT NULL, weapon_tag VARCHAR(32) NOT NULL, "
            + "skin_id VARCHAR(64) NOT NULL, "
            + "PRIMARY KEY (uuid, weapon_tag), "
            + "FOREIGN KEY (uuid) REFERENCES players(uuid) ON DELETE CASCADE, "
            + "FOREIGN KEY (skin_id) REFERENCES skin_definitions(skin_id) ON DELETE CASCADE)"
        };
        try (Connection c = getConnection(); Statement s = c.createStatement()) {
            for (String sql : tables) {
                s.execute(sql);
            }
            // косметика и экономика (этап 8 беты): раньше были только в sql/schema.sql — на чистой БД магазин,
            // инвентарь и аудит-лог падали «table doesn't exist». Данные не трогаются (IF NOT EXISTS).
            for (String sql : cosmeticTables()) {
                try { s.execute(sql); } catch (Exception e) { migrationFailed(e); }
            }
            // праздничные события (docs/HOLIDAY_EVENTS_PLAN.md §4): событие, валюта, предложения дня, общая цель
            for (String sql : com.pwp.core.holiday.HolidayRepository.TABLES) {
                try { s.execute(sql); } catch (Exception e) { migrationFailed(e); }
            }
            // персонал (docs/STAFF_PLAN.md): переопределения прав, журнал игры и сайта, заметки о игроке
            for (String sql : com.pwp.core.staff.StaffRepository.TABLES) {
                try { s.execute(sql); } catch (Exception e) { migrationFailed(e); }
            }
            // аккаунт вне лаунчера (docs/LAUNCH_PROGRAM.md, волна 2): веб-сессии, одноразовые коды, журнал регистраций
            for (String sql : AccountRepository.TABLES) {
                try { s.execute(sql); } catch (Exception e) { migrationFailed(e); }
            }
            // старая схема создавала UNIQUE-индекс «telegram_id»; поиск идёт по idx_players_telegram (TelegramShare)
            try { s.execute("ALTER TABLE players DROP INDEX telegram_id"); } catch (Exception e) { migrationFailed(e); }
            // код восстановления пароля (bcrypt; сам код показывается игроку один раз)
            migrateAddColumn(s, "players", "recovery_hash",
                    "ALTER TABLE players ADD COLUMN IF NOT EXISTS recovery_hash VARCHAR(100) DEFAULT NULL");
            // категория наказания (шаблон лестницы PunishTemplates): повтор по категории — строже
            // имена предмета каталога на языках (выдача без кода, docs/STAFF_PLAN.md §6)
            migrateAddColumn(s, "skin_definitions", "names_json",
                    "ALTER TABLE skin_definitions ADD COLUMN names_json TEXT DEFAULT NULL");
            migrateAddColumn(s, "punishment_history", "category",
                    "ALTER TABLE punishment_history ADD COLUMN category VARCHAR(24) DEFAULT NULL AFTER type");
            // кейсы (docs/SKINS_CASES_PLAN.md): у экземпляра предмета — номер, износ, узор, счётчик, гравировка,
            // откуда выпал и мягкое «распылено» (история остаётся, Арсенал видит только salvaged_at IS NULL)
            for (String[] col : PLAYER_COSMETICS_CASE_COLUMNS) {
                migrateAddColumn(s, "player_cosmetics", col[0], "ALTER TABLE player_cosmetics ADD COLUMN " + col[0] + " " + col[1]);
            }
            // встроенный ножевой кейс (tools/generate_knife_pack.py): недостающее — INSERT IGNORE, правки админа целы
            com.pwp.core.cases.CaseCatalog.seed(c);
            s.execute("INSERT IGNORE INTO reward_config (action, xp_reward, coins_reward, score_reward) VALUES "
                    + "('KILL', 50, 10, 100), ('ASSIST', 25, 5, 25), ('VEHICLE_KILL', 150, 30, 150), "
                    + "('CAPTURE', 100, 25, 200), ('REVIVE', 75, 15, 75), ('WIN', 200, 50, 0), "
                    + "('LOSS', 100, 20, 0), ('TIME_MINUTE', 10, 0, 0), ('HEADSHOT', 25, 5, 50), "
                    + "('TEAMKILL', -50, -10, -50)");
            log.info("Database tables verified");

            // Была разовая миграция INT FK -> UUID FK, которая DROP'ала player_logs/password_resets/
            // twofa_codes/trusted_ips/broadcast_log/accounts на КАЖДОМ старте (аудит терялся при рестарте).
            // Таблицы давно в новой схеме и создаются ниже через CREATE TABLE IF NOT EXISTS — блок удалён.

            // Migration: sessions v2 columns
            String[] sessionMigrations = {
                "ALTER TABLE sessions ADD COLUMN access_token VARCHAR(128) DEFAULT NULL",
                "ALTER TABLE sessions ADD COLUMN refresh_token VARCHAR(128) DEFAULT NULL",
                "ALTER TABLE sessions ADD COLUMN session_key VARCHAR(64) DEFAULT NULL",
                "ALTER TABLE sessions ADD COLUMN hwid VARCHAR(64) DEFAULT NULL",
                "ALTER TABLE sessions ADD COLUMN hmac_secret VARCHAR(64) DEFAULT NULL",
                "ALTER TABLE sessions ADD COLUMN last_heartbeat DATETIME DEFAULT NULL",
                "ALTER TABLE sessions ADD INDEX idx_access_token (access_token)",
                "ALTER TABLE sessions ADD INDEX idx_refresh_token (refresh_token)"
            };
            for (String sql : sessionMigrations) {
                try { s.execute(sql); } catch (Exception ignored) { migrationFailed(ignored); }
            }

            // server_tokens заменена auth_tokens и кодом не читается; саму таблицу core не удаляет: удаление таблиц
            // и данных — только вручную с «ок» владельца (BACKEND_NORMALIZE_PLAN, этап 5)
            // Migration: add accountId as permanent player identity
            try { s.execute("ALTER TABLE players ADD COLUMN id BIGINT AUTO_INCREMENT UNIQUE FIRST"); } catch (Exception ignored) { migrationFailed(ignored); }

            // Миграция: обращения вместо одиночных жалоб (просьбы о помощи, склейка повторов, вердикт)
            for (String sql : new String[] {
                "ALTER TABLE player_reports ADD COLUMN kind VARCHAR(8) NOT NULL DEFAULT 'report'",
                "ALTER TABLE player_reports ADD COLUMN hits INT NOT NULL DEFAULT 1",
                "ALTER TABLE player_reports ADD COLUMN updated_at BIGINT NOT NULL DEFAULT 0",
                "ALTER TABLE player_reports ADD COLUMN claimed_by VARCHAR(32) NOT NULL DEFAULT ''",
                "ALTER TABLE player_reports ADD COLUMN verdict VARCHAR(16) NOT NULL DEFAULT ''",
                "ALTER TABLE player_reports ADD INDEX idx_reports_reporter (reporter_uuid, id)"
            }) {
                try { s.execute(sql); } catch (Exception ignored) { migrationFailed(ignored); }
            }
            // Миграция: кто ведёт обращение — когда взял, кому передано выше и почему (TicketClaim; сайт и F6)
            for (String sql : new String[] {
                "ALTER TABLE player_reports ADD COLUMN IF NOT EXISTS claimed_at BIGINT NOT NULL DEFAULT 0",
                "ALTER TABLE player_reports ADD COLUMN IF NOT EXISTS escalated_to VARCHAR(16) NOT NULL DEFAULT ''",
                "ALTER TABLE player_reports ADD COLUMN IF NOT EXISTS escalate_reason VARCHAR(200) NOT NULL DEFAULT ''"
            }) {
                try { s.execute(sql); } catch (Exception ignored) { migrationFailed(ignored); }
            }

            // Миграция: параметры дивизии (фича 8 AAS) — лимит ФОБов, прибавка к сбросу, стартовые тикеты; 0 — по умолчанию
            for (String sql : new String[] {
                "ALTER TABLE faction_divisions ADD COLUMN max_fobs INT NOT NULL DEFAULT 0",
                "ALTER TABLE faction_divisions ADD COLUMN supply_bonus INT NOT NULL DEFAULT 0",
                "ALTER TABLE faction_divisions ADD COLUMN start_tickets INT NOT NULL DEFAULT 0",
                // свои лимиты ролей и киты дивизии (JSON; NULL — нет)
                "ALTER TABLE faction_divisions ADD COLUMN role_limits TEXT NULL",
                "ALTER TABLE faction_divisions ADD COLUMN kits MEDIUMTEXT NULL"
            }) {
                try { s.execute(sql); } catch (Exception ignored) { migrationFailed(ignored); }
            }

            // Миграция: скин машины пула (SkinId SBW/FCP) — content/factions/<ф>/vehicles.toml, поле skin
            try { s.execute("ALTER TABLE faction_vehicles ADD COLUMN skin VARCHAR(64) NOT NULL DEFAULT '' AFTER category"); } catch (Exception ignored) { migrationFailed(ignored); }
            // Миграция: новости — разослать ли ботами в Telegram и Discord (пульт PWP, bots/news_feed.py)
            try { s.execute("ALTER TABLE news ADD COLUMN notify_tg TINYINT NOT NULL DEFAULT 1 AFTER published"); } catch (Exception ignored) { migrationFailed(ignored); }
            try { s.execute("ALTER TABLE news ADD COLUMN notify_discord TINYINT NOT NULL DEFAULT 1 AFTER notify_tg"); } catch (Exception ignored) { migrationFailed(ignored); }
            // Миграция: начало ивента у новости (лаунчер — «Напомнить за 15 мин»), 0 — нет
            try { s.execute("ALTER TABLE news ADD COLUMN starts_at BIGINT NOT NULL DEFAULT 0 AFTER author"); } catch (Exception ignored) { migrationFailed(ignored); }
            // Миграция: отложенная публикация новости — publish_at (мс): с этого момента новость видна в публичной ленте
            // и боты рассылают её; у старых строк — время создания
            migrateAddColumn(s, "news", "publish_at", "ALTER TABLE news ADD COLUMN publish_at BIGINT NOT NULL DEFAULT 0 AFTER updated_at");
            try { s.execute("UPDATE news SET publish_at = created_at WHERE publish_at = 0"); } catch (Exception e) { migrationFailed(e); }

            // Migration: add missing columns to player_stats (safe, ignores duplicates)
            String[] migrations = {
                "ALTER TABLE player_stats ADD COLUMN vehicle_kills INT NOT NULL DEFAULT 0",
                "ALTER TABLE player_stats ADD COLUMN captures INT NOT NULL DEFAULT 0",
                "ALTER TABLE player_stats ADD COLUMN damage_dealt DOUBLE NOT NULL DEFAULT 0",
                "ALTER TABLE player_stats ADD COLUMN healing_done DOUBLE NOT NULL DEFAULT 0",
                "ALTER TABLE player_stats ADD COLUMN supplies_delivered INT NOT NULL DEFAULT 0",
                "ALTER TABLE player_stats ADD COLUMN longest_kill DOUBLE NOT NULL DEFAULT 0",
                "ALTER TABLE player_stats ADD COLUMN best_kill_streak INT NOT NULL DEFAULT 0",
                "ALTER TABLE player_stats ADD COLUMN matches_played INT NOT NULL DEFAULT 0",
                "ALTER TABLE player_stats ADD COLUMN vehicles_destroyed INT NOT NULL DEFAULT 0",
                "ALTER TABLE player_stats ADD COLUMN air_vehicles_destroyed INT NOT NULL DEFAULT 0",
                "ALTER TABLE player_stats ADD COLUMN team_kills INT NOT NULL DEFAULT 0",
                "ALTER TABLE player_stats ADD COLUMN current_win_streak INT NOT NULL DEFAULT 0",
                "ALTER TABLE player_stats ADD COLUMN best_win_streak INT NOT NULL DEFAULT 0",
                "ALTER TABLE player_stats ADD COLUMN survival_time BIGINT NOT NULL DEFAULT 0",
                "ALTER TABLE player_stats ADD COLUMN headshots INT NOT NULL DEFAULT 0",
                // этап 4: ассисты в профиль и топы (match_players.assists был, в player_stats — нет)
                "ALTER TABLE player_stats ADD COLUMN assists INT NOT NULL DEFAULT 0",
                "ALTER TABLE match_players ADD COLUMN assists INT NOT NULL DEFAULT 0",
                "ALTER TABLE match_players ADD COLUMN vehicle_kills INT NOT NULL DEFAULT 0",
                "ALTER TABLE match_players ADD COLUMN captures INT NOT NULL DEFAULT 0",
                "ALTER TABLE match_players ADD COLUMN revives INT NOT NULL DEFAULT 0",
                "ALTER TABLE match_players ADD COLUMN shots_fired INT NOT NULL DEFAULT 0",
                "ALTER TABLE match_players ADD COLUMN shots_hit INT NOT NULL DEFAULT 0",
                "ALTER TABLE match_players ADD COLUMN damage_dealt DOUBLE NOT NULL DEFAULT 0",
                "ALTER TABLE match_players ADD COLUMN healing_done DOUBLE NOT NULL DEFAULT 0",
                "ALTER TABLE match_players ADD COLUMN supplies_delivered INT NOT NULL DEFAULT 0",
                "ALTER TABLE match_players ADD COLUMN longest_kill DOUBLE NOT NULL DEFAULT 0",
                "ALTER TABLE match_players ADD COLUMN squad_id INT NOT NULL DEFAULT 0",
                "ALTER TABLE match_players ADD COLUMN was_squad_leader BOOLEAN NOT NULL DEFAULT FALSE",
                "ALTER TABLE match_players ADD COLUMN vehicles_destroyed INT NOT NULL DEFAULT 0",
                "ALTER TABLE match_players ADD COLUMN air_vehicles_destroyed INT NOT NULL DEFAULT 0",
                "ALTER TABLE match_players ADD COLUMN headshots INT NOT NULL DEFAULT 0",
                "ALTER TABLE players ADD COLUMN telegram_id BIGINT DEFAULT NULL",
                "ALTER TABLE players ADD COLUMN login VARCHAR(32) DEFAULT NULL",
                "ALTER TABLE players ADD COLUMN email VARCHAR(255) DEFAULT NULL",
                "ALTER TABLE players ADD COLUMN password_hash VARCHAR(255) DEFAULT NULL",
                "ALTER TABLE players ADD COLUMN hwid VARCHAR(255) DEFAULT NULL",
                "ALTER TABLE players ADD COLUMN privacy_policy_accepted BOOLEAN NOT NULL DEFAULT FALSE",
                "ALTER TABLE players ADD COLUMN launcher_2fa_enabled BOOLEAN NOT NULL DEFAULT FALSE",
                "ALTER TABLE players ADD COLUMN last_ip VARCHAR(45) DEFAULT NULL",
                    "ALTER TABLE players ADD INDEX idx_players_telegram (telegram_id)",
                "ALTER TABLE players ADD INDEX idx_players_login (login)",
                // по нику ищут профиль сайта, бан и привязку Discord — без индекса полный проход таблицы
                "ALTER TABLE players ADD INDEX idx_players_nickname (nickname)",
                "ALTER TABLE password_resets ADD COLUMN player_uuid VARCHAR(36) NOT NULL",
                "ALTER TABLE players ADD COLUMN banned_until DATETIME DEFAULT NULL",
                "ALTER TABLE hwid_bans ADD COLUMN banned_until DATETIME DEFAULT NULL",
                "ALTER TABLE hwid_bans ADD COLUMN created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP",
                "ALTER TABLE ip_blocks ADD COLUMN reason VARCHAR(256) DEFAULT NULL",
                "ALTER TABLE skin_definitions ADD COLUMN price INT NOT NULL DEFAULT 0"
            };
            // роли: валидны user/support/admin/owner (AccessLevel); старый дефолт 'PLAYER' -> 'user'
            try { s.execute("ALTER TABLE players ALTER COLUMN role SET DEFAULT 'user'"); } catch (Exception ignored) { migrationFailed(ignored); }
            try { s.execute("UPDATE players SET role = 'user' WHERE role IS NULL OR role = '' OR UPPER(role) = 'PLAYER'"); } catch (Exception ignored) { migrationFailed(ignored); }
            for (String sql : migrations) {
                try { s.execute(sql); } catch (Exception ignored) { migrationFailed(ignored); }
            }
            // 03.12: счётчики командной игры матча (ФОБы, ралли, защита, подвоз…) — match_players и player_stats
            for (String sql : MatchPlayerColumns.migrations()) {
                try { s.execute(sql); } catch (Exception ignored) { migrationFailed(ignored); }
            }

            // Recreate account FK tables after drop
            String[] accountTables = {
                "CREATE TABLE IF NOT EXISTS trusted_ips ("
                + "id INT AUTO_INCREMENT PRIMARY KEY, player_uuid VARCHAR(36) NOT NULL, "
                + "ip VARCHAR(45) NOT NULL, created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP, "
                + "UNIQUE KEY uk_player_ip (player_uuid, ip), "
                + "FOREIGN KEY (player_uuid) REFERENCES players(uuid) ON DELETE CASCADE)",

                "CREATE TABLE IF NOT EXISTS sessions ("
                + "id INT AUTO_INCREMENT PRIMARY KEY, player_uuid VARCHAR(36) NOT NULL, "
                + "token VARCHAR(128) NOT NULL UNIQUE, "
                + "access_token VARCHAR(128) DEFAULT NULL UNIQUE, "
                + "refresh_token VARCHAR(128) DEFAULT NULL UNIQUE, "
                + "session_key VARCHAR(64) DEFAULT NULL, "
                + "hwid VARCHAR(64) DEFAULT NULL, "
                + "hmac_secret VARCHAR(64) DEFAULT NULL, "
                + "ip VARCHAR(45) DEFAULT NULL, "
                + "last_heartbeat DATETIME DEFAULT NULL, "
                + "created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP, expires_at DATETIME NOT NULL, "
                + "FOREIGN KEY (player_uuid) REFERENCES players(uuid) ON DELETE CASCADE)",

                "CREATE TABLE IF NOT EXISTS twofa_codes ("
                + "id INT AUTO_INCREMENT PRIMARY KEY, player_uuid VARCHAR(36) NOT NULL, "
                + "code VARCHAR(6) NOT NULL, ip VARCHAR(45) DEFAULT NULL, "
                + "created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP, "
                + "expires_at DATETIME NOT NULL, used BOOLEAN NOT NULL DEFAULT FALSE, "
                + "FOREIGN KEY (player_uuid) REFERENCES players(uuid) ON DELETE CASCADE)",

                "CREATE TABLE IF NOT EXISTS password_resets ("
                + "id INT AUTO_INCREMENT PRIMARY KEY, player_uuid VARCHAR(36) NOT NULL, "
                + "admin_uuid VARCHAR(36) DEFAULT NULL, "
                + "status ENUM('pending', 'approved', 'rejected') NOT NULL DEFAULT 'pending', "
                + "created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP, resolved_at DATETIME DEFAULT NULL, "
                + "FOREIGN KEY (player_uuid) REFERENCES players(uuid) ON DELETE CASCADE, "
                + "FOREIGN KEY (admin_uuid) REFERENCES players(uuid) ON DELETE SET NULL)",

                "CREATE TABLE IF NOT EXISTS player_logs ("
                + "id INT AUTO_INCREMENT PRIMARY KEY, player_uuid VARCHAR(36) DEFAULT NULL, "
                + "action VARCHAR(64) NOT NULL, ip VARCHAR(45) DEFAULT NULL, "
                + "details TEXT DEFAULT NULL, created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP, "
                + "FOREIGN KEY (player_uuid) REFERENCES players(uuid) ON DELETE SET NULL)",

                "CREATE TABLE IF NOT EXISTS broadcast_log ("
                + "id INT AUTO_INCREMENT PRIMARY KEY, admin_uuid VARCHAR(36) NOT NULL, "
                + "message TEXT NOT NULL, recipient_count INT NOT NULL DEFAULT 0, "
                + "created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP, "
                + "FOREIGN KEY (admin_uuid) REFERENCES players(uuid) ON DELETE CASCADE)"
            };
            for (String sql : accountTables) {
                try { s.execute(sql); } catch (Exception ignored) { migrationFailed(ignored); }
            }

            // Launcher tables
            String[] launcherTables = {
                "CREATE TABLE IF NOT EXISTS launcher_versions ("
                + "id INT AUTO_INCREMENT PRIMARY KEY, version VARCHAR(16) NOT NULL, "
                + "url VARCHAR(512) NOT NULL, sha256 VARCHAR(64) NOT NULL, "
                + "changelog TEXT, mandatory BOOLEAN NOT NULL DEFAULT TRUE, "
                + "created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP)",

                "CREATE TABLE IF NOT EXISTS file_manifests ("
                + "id INT AUTO_INCREMENT PRIMARY KEY, file_path VARCHAR(512) NOT NULL, "
                + "file_size BIGINT NOT NULL, sha256 VARCHAR(64) NOT NULL, "
                + "version VARCHAR(32) NOT NULL DEFAULT 'latest', "
                + "category VARCHAR(32) NOT NULL DEFAULT 'game', "
                + "mod_name VARCHAR(128) DEFAULT NULL, "
                + "mod_description TEXT DEFAULT NULL, "
                + "mod_optional BOOLEAN NOT NULL DEFAULT FALSE, "
                + "updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP, "
                + "UNIQUE KEY uk_file_version (file_path(255), version(32), category(32)))",

                "CREATE TABLE IF NOT EXISTS hwid_bans ("
                + "id INT AUTO_INCREMENT PRIMARY KEY, hwid VARCHAR(64) NOT NULL, "
                + "reason TEXT, banned_by VARCHAR(36), "
                + "created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP, "
                + "INDEX idx_hwid (hwid))",

                "CREATE TABLE IF NOT EXISTS hwid_history ("
                + "id INT AUTO_INCREMENT PRIMARY KEY, account_uuid VARCHAR(36) NOT NULL, "
                + "hwid VARCHAR(64) NOT NULL, hwid_components TEXT, "
                + "pc_name VARCHAR(128), ip VARCHAR(45), "
                + "flags INT NOT NULL DEFAULT 0, "
                + "created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP, "
                + "FOREIGN KEY (account_uuid) REFERENCES players(uuid) ON DELETE CASCADE)",

                "CREATE TABLE IF NOT EXISTS auth_tokens ("
                + "id BIGINT AUTO_INCREMENT PRIMARY KEY, "
                + "account_id BIGINT NOT NULL, "
                + "token VARCHAR(64) NOT NULL UNIQUE, "
                + "created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP, "
                + "expires_at DATETIME NOT NULL, "
                + "revoked BOOLEAN NOT NULL DEFAULT FALSE, "
                + "last_used_at DATETIME DEFAULT NULL, "
                + "FOREIGN KEY (account_id) REFERENCES players(id) ON DELETE CASCADE)",

                "CREATE TABLE IF NOT EXISTS punishment_history ("
                + "id BIGINT AUTO_INCREMENT PRIMARY KEY, "
                + "player_uuid VARCHAR(36) NOT NULL, "
                + "type VARCHAR(32) NOT NULL, "
                + "reason TEXT, "
                + "admin_uuid VARCHAR(36) DEFAULT NULL, "
                + "duration_minutes INT DEFAULT NULL, "
                + "expires_at DATETIME DEFAULT NULL, "
                + "created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP, "
                + "INDEX idx_ph_player (player_uuid), "
                + "INDEX idx_ph_type (type), "
                + "FOREIGN KEY (player_uuid) REFERENCES players(uuid) ON DELETE CASCADE)",

                "CREATE TABLE IF NOT EXISTS anticheat_blacklist ("
                + "id INT AUTO_INCREMENT PRIMARY KEY, "
                + "kind VARCHAR(64) NOT NULL DEFAULT '', "
                + "pattern VARCHAR(512) NOT NULL, "
                + "match_type VARCHAR(16) NOT NULL DEFAULT 'substring', "
                + "hash VARCHAR(64) NOT NULL DEFAULT '', "
                + "severity INT NOT NULL DEFAULT 0, "
                + "enabled BOOLEAN NOT NULL DEFAULT TRUE, "
                + "created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP, "
                + "updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP, "
                + "UNIQUE KEY uk_ac_pattern (pattern(255)))",

                "CREATE TABLE IF NOT EXISTS anticheat_sessions ("
                + "id BIGINT AUTO_INCREMENT PRIMARY KEY, "
                + "player_uuid VARCHAR(36) NOT NULL, "
                + "launch_token VARCHAR(64) NOT NULL UNIQUE, "
                + "hwid VARCHAR(64) DEFAULT NULL, "
                + "last_heartbeat DATETIME DEFAULT NULL, "
                + "revoked TINYINT NOT NULL DEFAULT 0, "
                + "revoke_reason VARCHAR(32) NOT NULL DEFAULT '', "
                + "created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP, "
                + "expires_at DATETIME NOT NULL, "
                + "FOREIGN KEY (player_uuid) REFERENCES players(uuid) ON DELETE CASCADE, "
                + "INDEX idx_ac_sess (player_uuid, expires_at))",

                "CREATE TABLE IF NOT EXISTS anticheat_detections ("
                + "id BIGINT AUTO_INCREMENT PRIMARY KEY, "
                + "player_uuid VARCHAR(36) DEFAULT NULL, "
                + "launch_token VARCHAR(64) DEFAULT NULL, "
                + "source VARCHAR(16) NOT NULL DEFAULT 'launcher', "
                + "type VARCHAR(32) NOT NULL, "
                + "signature TEXT, "
                + "details TEXT, "
                + "severity INT NOT NULL DEFAULT 0, "
                + "created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP, "
                + "FOREIGN KEY (player_uuid) REFERENCES players(uuid) ON DELETE SET NULL, "
                + "INDEX idx_ac_det_created (created_at), "
                + "INDEX idx_ac_det_token (launch_token))",

                "CREATE TABLE IF NOT EXISTS anticheat_screenshots ("
                + "id BIGINT AUTO_INCREMENT PRIMARY KEY, "
                + "player_uuid VARCHAR(36) DEFAULT NULL, "
                + "file_path VARCHAR(512) NOT NULL, "
                + "width INT NOT NULL DEFAULT 0, "
                + "height INT NOT NULL DEFAULT 0, "
                + "created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP, "
                + "FOREIGN KEY (player_uuid) REFERENCES players(uuid) ON DELETE SET NULL, "
                + "INDEX idx_ac_shot (created_at))",

                // запросы кадра экрана (правило или модератор) — они же аудит: кто, когда, зачем
                "CREATE TABLE IF NOT EXISTS anticheat_screenshot_requests ("
                + "id VARCHAR(40) PRIMARY KEY, "
                + "player_uuid VARCHAR(36) NOT NULL, "
                + "requested_by VARCHAR(64) NOT NULL, "
                + "reason VARCHAR(255) NOT NULL DEFAULT '', "
                + "created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP, "
                + "fulfilled_at DATETIME DEFAULT NULL, "
                + "screenshot_id BIGINT DEFAULT NULL, "
                + "INDEX idx_ac_shotreq_player (player_uuid, fulfilled_at))",

                // время игры ролями (ранги ролей, фича 9 AAS) — то же, что sql/migration_add_player_role_time.sql
                "CREATE TABLE IF NOT EXISTS player_role_time ("
                + "player_uuid VARCHAR(36) NOT NULL, "
                + "role VARCHAR(32) NOT NULL, "
                + "seconds BIGINT NOT NULL DEFAULT 0, "
                + "PRIMARY KEY (player_uuid, role))",

                // дивизии (составы) фракций, этап 6 ROADMAP — то же, что sql/migration_add_faction_divisions.sql
                "CREATE TABLE IF NOT EXISTS faction_divisions ("
                + "id BIGINT AUTO_INCREMENT PRIMARY KEY, "
                + "faction VARCHAR(64) NOT NULL, "
                + "division_id VARCHAR(64) NOT NULL, "
                + "display_name VARCHAR(128) NOT NULL, "
                + "modes VARCHAR(255) NOT NULL DEFAULT '', "
                + "map_sizes VARCHAR(64) NOT NULL DEFAULT '', "
                + "vehicles MEDIUMTEXT NOT NULL, "
                + "updated_at BIGINT NOT NULL, "
                + "max_fobs INT NOT NULL DEFAULT 0, "
                + "supply_bonus INT NOT NULL DEFAULT 0, "
                + "start_tickets INT NOT NULL DEFAULT 0, "
                + "role_limits TEXT NULL, "
                + "kits MEDIUMTEXT NULL, "
                + "UNIQUE KEY uq_faction_division (faction, division_id))",

                // версии раскладки карты из редактора — то же, что sql/migration_add_map_layout_versions.sql
                // (раньше только ручная миграция: без неё «Сохранить навсегда» падал на свежей БД)
                "CREATE TABLE IF NOT EXISTS map_layout_versions ("
                + "id BIGINT AUTO_INCREMENT PRIMARY KEY, "
                + "map_name VARCHAR(64) NOT NULL, "
                + "json MEDIUMTEXT NOT NULL, "
                + "author_uuid VARCHAR(36) NOT NULL, "
                + "author_name VARCHAR(32) NOT NULL, "
                + "created_at BIGINT NOT NULL, "
                + "comment VARCHAR(200) NOT NULL DEFAULT '', "
                + "INDEX idx_map_layout_versions_map (map_name, id))",

                // новости (этап 17b): сайт, лаунчер, игра — то же, что sql/migration_add_news.sql
                "CREATE TABLE IF NOT EXISTS news ("
                + "id BIGINT AUTO_INCREMENT PRIMARY KEY, "
                + "title VARCHAR(120) NOT NULL, "
                + "body TEXT NOT NULL, "
                + "tag VARCHAR(24) NOT NULL DEFAULT 'news', "
                + "image_url VARCHAR(255) NOT NULL DEFAULT '', "
                + "pinned TINYINT NOT NULL DEFAULT 0, "
                + "published TINYINT NOT NULL DEFAULT 1, "
                + "notify_tg TINYINT NOT NULL DEFAULT 1, "
                + "notify_discord TINYINT NOT NULL DEFAULT 1, "
                + "author VARCHAR(32) NOT NULL DEFAULT '', "
                + "starts_at BIGINT NOT NULL DEFAULT 0, "
                + "created_at BIGINT NOT NULL, "
                + "updated_at BIGINT NOT NULL, "
                + "publish_at BIGINT NOT NULL DEFAULT 0, "
                + "INDEX idx_news_feed (published, pinned, created_at))",

                // жалобы игроков (этап 10a): пишут игровые серверы, читают F6 и боты
                "CREATE TABLE IF NOT EXISTS player_reports ("
                + "id BIGINT AUTO_INCREMENT PRIMARY KEY, "
                + "server VARCHAR(64) NOT NULL DEFAULT '', "
                + "reporter_uuid VARCHAR(36) NOT NULL, "
                + "reporter_name VARCHAR(16) NOT NULL, "
                + "target_uuid VARCHAR(36) NOT NULL, "
                + "target_name VARCHAR(16) NOT NULL, "
                + "reason VARCHAR(24) NOT NULL, "
                + "details VARCHAR(300) NOT NULL DEFAULT '', "
                + "status VARCHAR(8) NOT NULL DEFAULT 'open', "
                + "handled_by VARCHAR(32) DEFAULT NULL, "
                + "created_at BIGINT NOT NULL, "
                + "closed_at BIGINT NOT NULL DEFAULT 0, "
                + "kind VARCHAR(8) NOT NULL DEFAULT 'report', "
                + "hits INT NOT NULL DEFAULT 1, "
                + "updated_at BIGINT NOT NULL DEFAULT 0, "
                + "claimed_by VARCHAR(32) NOT NULL DEFAULT '', "
                + "verdict VARCHAR(16) NOT NULL DEFAULT '', "
                + "claimed_at BIGINT NOT NULL DEFAULT 0, "
                + "escalated_to VARCHAR(16) NOT NULL DEFAULT '', "
                + "escalate_reason VARCHAR(200) NOT NULL DEFAULT '', "
                + "INDEX idx_reports_status (status, id), "
                + "INDEX idx_reports_reporter (reporter_uuid, id), "
                + "INDEX idx_reports_target (target_uuid))",

                // переписка по обращению и ответы, ждущие игрока — то же, что sql/migration_add_report_tickets.sql
                "CREATE TABLE IF NOT EXISTS report_messages ("
                + "id BIGINT AUTO_INCREMENT PRIMARY KEY, "
                + "report_id BIGINT NOT NULL, "
                + "author_name VARCHAR(32) NOT NULL, "
                + "staff TINYINT NOT NULL DEFAULT 0, "
                + "text VARCHAR(300) NOT NULL, "
                + "created_at BIGINT NOT NULL, "
                + "INDEX idx_report_messages (report_id, id))",
                "CREATE TABLE IF NOT EXISTS player_inbox ("
                + "id BIGINT AUTO_INCREMENT PRIMARY KEY, "
                + "uuid VARCHAR(36) NOT NULL, "
                + "report_id BIGINT NOT NULL, "
                + "kind VARCHAR(8) NOT NULL, "
                + "subject VARCHAR(16) NOT NULL DEFAULT '', "
                + "author VARCHAR(32) NOT NULL DEFAULT '', "
                + "verdict VARCHAR(16) NOT NULL DEFAULT '', "
                + "text VARCHAR(300) NOT NULL DEFAULT '', "
                + "created_at BIGINT NOT NULL, "
                + "delivered_at BIGINT NOT NULL DEFAULT 0, "
                + "INDEX idx_inbox_wait (delivered_at, uuid))",

                // привязка Discord-аккаунта (этап 10d): один Discord — один игрок
                "CREATE TABLE IF NOT EXISTS discord_links ("
                + "uuid VARCHAR(36) PRIMARY KEY, "
                + "discord_id VARCHAR(25) NOT NULL, "
                + "linked_at BIGINT NOT NULL, "
                + "UNIQUE KEY uq_discord_id (discord_id))",

                // этап 6 беты: задания недели — прогресс по игроку (sql/migration_add_progress_feedback_funnel.sql)
                "CREATE TABLE IF NOT EXISTS weekly_quest_progress ("
                + "uuid VARCHAR(36) NOT NULL, "
                + "week_start DATE NOT NULL, "
                + "quest_id VARCHAR(24) NOT NULL, "
                + "progress INT NOT NULL DEFAULT 0, "
                + "target INT NOT NULL DEFAULT 0, "
                + "completed_at BIGINT NOT NULL DEFAULT 0, "
                + "updated_at BIGINT NOT NULL DEFAULT 0, "
                + "PRIMARY KEY (uuid, week_start, quest_id))",

                // этап 7: «Баг или идея» из игры (хвост лога уже без секретов — чистят клиент и сервер)
                "CREATE TABLE IF NOT EXISTS player_feedback ("
                + "id BIGINT AUTO_INCREMENT PRIMARY KEY, "
                + "kind VARCHAR(8) NOT NULL, "
                + "uuid VARCHAR(36) NOT NULL, "
                + "name VARCHAR(16) NOT NULL, "
                + "server VARCHAR(64) NOT NULL DEFAULT '', "
                + "map_name VARCHAR(64) NOT NULL DEFAULT '', "
                + "mode VARCHAR(32) NOT NULL DEFAULT '', "
                + "pos VARCHAR(64) NOT NULL DEFAULT '', "
                + "versions VARCHAR(255) NOT NULL DEFAULT '', "
                + "text TEXT NOT NULL, "
                + "log_tail MEDIUMTEXT, "
                + "status VARCHAR(8) NOT NULL DEFAULT 'open', "
                + "created_at BIGINT NOT NULL, "
                + "closed_at BIGINT NOT NULL DEFAULT 0, "
                + "INDEX idx_feedback_status (status, id), "
                + "INDEX idx_feedback_uuid (uuid, created_at))",

                // переписка по багу или идее: реплики игрока и админа, смена статуса (status не пуст)
                "CREATE TABLE IF NOT EXISTS feedback_messages ("
                + "id BIGINT AUTO_INCREMENT PRIMARY KEY, "
                + "feedback_id BIGINT NOT NULL, "
                + "author_name VARCHAR(32) NOT NULL, "
                + "staff TINYINT NOT NULL DEFAULT 0, "
                + "text VARCHAR(300) NOT NULL DEFAULT '', "
                + "status VARCHAR(8) NOT NULL DEFAULT '', "
                + "created_at BIGINT NOT NULL, "
                + "INDEX idx_feedback_messages (feedback_id, id))",

                // этап 7: воронка новичка — события шагов (пишут серверы лобби и матча)
                "CREATE TABLE IF NOT EXISTS funnel_events ("
                + "id BIGINT AUTO_INCREMENT PRIMARY KEY, "
                + "uuid VARCHAR(36) NOT NULL, "
                + "step VARCHAR(16) NOT NULL, "
                + "server VARCHAR(64) NOT NULL DEFAULT '', "
                + "created_at BIGINT NOT NULL, "
                + "INDEX idx_funnel_time (created_at), "
                + "INDEX idx_funnel_uuid (uuid))"
            };
            for (String sql : launcherTables) {
                try { s.execute(sql); } catch (Exception ignored) { migrationFailed(ignored); }
            }
            // кланы и турниры (docs/SOCIAL_PLAN.md, sql/migration_add_clans.sql)
            for (String sql : SocialSchema.tables()) {
                try { s.execute(sql); } catch (Exception e) { migrationFailed(e); }
            }
            for (String sql : SocialSchema.migrations()) {
                try { s.execute(sql); } catch (Exception e) { migrationFailed(e); }
            }
            // «Поддержка PWP» (docs/SUPPORT.md, sql/migration_add_support.sql)
            for (String sql : com.pwp.core.support.SupportRepository.tables()) {
                try { s.execute(sql); } catch (Exception e) { migrationFailed(e); }
            }
            // «Баг или идея»: текст до 2000 символов (было VARCHAR(600)) и лимит частоты по uuid (FeedbackLimits)
            try { s.execute("ALTER TABLE player_feedback MODIFY text TEXT NOT NULL"); } catch (Exception e) { migrationFailed(e); }
            try { s.execute("ALTER TABLE player_feedback ADD INDEX idx_feedback_uuid (uuid, created_at)"); } catch (Exception e) { migrationFailed(e); }

            // «Баг или идея»: связь автора и время изменения; переписка — feedback_messages
            // (sql/migration_add_feedback_replies.sql)
            migrateAddColumn(s, "player_feedback", "contact",
                "ALTER TABLE player_feedback ADD COLUMN contact VARCHAR(48) NOT NULL DEFAULT ''");
            migrateAddColumn(s, "player_feedback", "updated_at",
                "ALTER TABLE player_feedback ADD COLUMN updated_at BIGINT NOT NULL DEFAULT 0");

            // ── Миграции античита для существующих БД ──
            migrateAddColumn(s, "anticheat_blacklist", "hash",
                "ALTER TABLE anticheat_blacklist ADD COLUMN hash VARCHAR(64) NOT NULL DEFAULT '' AFTER match_type");
            migrateAddColumn(s, "anticheat_blacklist", "updated_at",
                "ALTER TABLE anticheat_blacklist ADD COLUMN updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP AFTER created_at");
            migrateAddColumn(s, "anticheat_sessions", "revoked",
                "ALTER TABLE anticheat_sessions ADD COLUMN revoked TINYINT NOT NULL DEFAULT 0 AFTER last_heartbeat");
            // почему отозвана: files — файлы игры не совпали с манифестом (LauncherPresence, anticheat.enforceFiles)
            migrateAddColumn(s, "anticheat_sessions", "revoke_reason",
                "ALTER TABLE anticheat_sessions ADD COLUMN IF NOT EXISTS revoke_reason VARCHAR(32) NOT NULL DEFAULT '' AFTER revoked");
            migrateAddColumn(s, "anticheat_detections", "details",
                "ALTER TABLE anticheat_detections ADD COLUMN details TEXT AFTER signature");
            // веб-модерация: вердикт по детекту (ложное срабатывание / подтверждён) и кто его вынес
            migrateAddColumn(s, "anticheat_detections", "verdict",
                "ALTER TABLE anticheat_detections ADD COLUMN verdict VARCHAR(16) DEFAULT NULL");
            migrateAddColumn(s, "anticheat_detections", "verdict_by",
                "ALTER TABLE anticheat_detections ADD COLUMN verdict_by VARCHAR(64) DEFAULT NULL");
            // кадр — только по запросу: какой запрос, кто и зачем
            migrateAddColumn(s, "anticheat_screenshots", "request_id",
                "ALTER TABLE anticheat_screenshots ADD COLUMN request_id VARCHAR(40) DEFAULT NULL");
            migrateAddColumn(s, "anticheat_screenshots", "requested_by",
                "ALTER TABLE anticheat_screenshots ADD COLUMN requested_by VARCHAR(64) DEFAULT NULL");
            migrateAddColumn(s, "anticheat_screenshots", "reason",
                "ALTER TABLE anticheat_screenshots ADD COLUMN reason VARCHAR(255) DEFAULT NULL");
            // этап 7 (D1/D7): когда матч записан в core — ended_at в match_history строкой времени сервера матча
            migrateAddColumn(s, "match_history", "saved_at",
                "ALTER TABLE match_history ADD COLUMN saved_at BIGINT NOT NULL DEFAULT 0");
            // ключ повтора записи матча (BACKEND_NORMALIZE_PLAN S7): новая колонка — у старых строк NULL, а NULL в
            // UNIQUE не сталкиваются, так что индекс на живой БД встаёт без чистки. Не встал (дубли, права) —
            // предупреждение и старт дальше: MatchRepository сверяет ключ запросом и без индекса
            migrateAddColumn(s, "match_history", MatchHistorySchema.MATCH_KEY,
                "ALTER TABLE match_history ADD COLUMN match_key VARCHAR(120) NULL DEFAULT NULL");
            try { s.execute("ALTER TABLE match_history ADD UNIQUE KEY uq_match_history_key (match_key)"); }
            catch (Exception e) { migrationFailed(e); }
            // ключ match_history: match_id (schema.sql и новые БД) или id (БД, созданные core до 30.11.2026)
            MatchHistorySchema.detect(c);
            // скины стволов (этап 11): role = GunId TaCZ ("cib:ak74", "maxstuff:m320t") — 32 символов мало;
            // расширение колонки, данные не трогаются; повторный запуск — no-op
            try { s.execute("ALTER TABLE player_equipment MODIFY role VARCHAR(96) NOT NULL DEFAULT 'ALL'"); }
            catch (Exception e) { migrationFailed(e); }
            // GunId TaCZ в скине ствола длиннее 32 символов (WeaponSkin.MAX_ID = 96) — расширение, данные не трогаются
            try { s.execute("ALTER TABLE skin_definitions MODIFY weapon_tag VARCHAR(96) NOT NULL DEFAULT 'any'"); }
            catch (Exception e) { migrationFailed(e); }
            // номер платежа — уникальный (на будущее: повтор вебхука не зачислит дважды); дубль ключа — штатно
            try { s.execute("ALTER TABLE donation_transactions ADD UNIQUE KEY uq_donation_payment (payment_id)"); }
            catch (Exception e) { migrationFailed(e); }
        } catch (Exception e) {
            log.error("Таблицы не созданы: {}", e.getMessage(), e);
            SCHEMA_PROBLEMS.add("createTables: " + e.getMessage());
        }
    }

    /**
     * Таблицы косметики, магазина, аудита и доната — те же колонки, что в {@code sql/schema.sql} (тест
     * {@code CosmeticSchemaTest}), индексы — внутри CREATE (у MySQL нет CREATE INDEX IF NOT EXISTS). Порядок важен:
     * {@code player_equipment} ссылается на {@code player_cosmetics}. {@code player_mastery} — счётчики мастерства
     * ролей (подъёмы, подвоз, победы отряда) для титулов и нашивок ({@code CosmeticRules}).
     */
    /** Колонки экземпляра предмета кейса в {@code player_cosmetics} (имя, тип) — и в CREATE, и миграцией старых БД. */
    static final String[][] PLAYER_COSMETICS_CASE_COLUMNS = {
        {"serial", "INT DEFAULT NULL"},
        {"wear", "INT DEFAULT NULL"},
        {"pattern", "INT DEFAULT NULL"},
        {"kills", "INT NOT NULL DEFAULT 0"},
        {"nametag", "VARCHAR(24) DEFAULT NULL"},
        {"origin_case", "VARCHAR(64) DEFAULT NULL"},
        {"salvaged_at", "DATETIME DEFAULT NULL"},
    };

    static String[] cosmeticTables() {
        StringBuilder caseCols = new StringBuilder();
        for (String[] col : PLAYER_COSMETICS_CASE_COLUMNS) caseCols.append(col[0]).append(' ').append(col[1]).append(", ");
        return new String[] {
            "CREATE TABLE IF NOT EXISTS player_cosmetics ("
                    + "item_uuid VARCHAR(36) PRIMARY KEY, "
                    + "player_uuid VARCHAR(36) NOT NULL, "
                    + "skin_id VARCHAR(64) NOT NULL, "
                    + "slot_type VARCHAR(32) NOT NULL, "
                    + "rarity VARCHAR(16) NOT NULL DEFAULT 'COMMON', "
                    + "obtained_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP, "
                    + "source VARCHAR(32) NOT NULL, "
                    + "tradeable BOOLEAN NOT NULL DEFAULT TRUE, "
                    + "deletable BOOLEAN NOT NULL DEFAULT TRUE, "
                    + caseCols
                    + "INDEX idx_player_cosmetics_player (player_uuid), "
                    + "FOREIGN KEY (player_uuid) REFERENCES players(uuid) ON DELETE CASCADE)",
            "CREATE TABLE IF NOT EXISTS player_equipment ("
                    + "uuid VARCHAR(36) NOT NULL, "
                    + "slot_type VARCHAR(32) NOT NULL, "
                    + "role VARCHAR(96) NOT NULL DEFAULT 'ALL', "
                    + "item_uuid VARCHAR(36) NOT NULL, "
                    + "PRIMARY KEY (uuid, slot_type, role), "
                    + "INDEX idx_player_equipment_player (uuid), "
                    + "FOREIGN KEY (uuid) REFERENCES players(uuid) ON DELETE CASCADE, "
                    + "FOREIGN KEY (item_uuid) REFERENCES player_cosmetics(item_uuid) ON DELETE CASCADE)",
            "CREATE TABLE IF NOT EXISTS shop_items ("
                    + "skin_id VARCHAR(64) PRIMARY KEY, "
                    + "name VARCHAR(64) NOT NULL, "
                    + "description TEXT, "
                    + "slot_type VARCHAR(32) NOT NULL, "
                    + "rarity VARCHAR(16) NOT NULL DEFAULT 'COMMON', "
                    + "price_coins INT NOT NULL DEFAULT 0, "
                    + "price_real DECIMAL(10,2), "
                    + "model_path VARCHAR(255), "
                    + "enabled BOOLEAN NOT NULL DEFAULT TRUE, "
                    + "created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP)",
            "CREATE TABLE IF NOT EXISTS operation_logs ("
                    + "id BIGINT AUTO_INCREMENT PRIMARY KEY, "
                    + "uuid VARCHAR(36) NOT NULL, "
                    + "operation_type VARCHAR(32) NOT NULL, "
                    + "amount BIGINT DEFAULT 0, "
                    + "details JSON, "
                    + "created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP, "
                    + "INDEX idx_operation_logs_uuid (uuid), "
                    + "INDEX idx_operation_logs_type (operation_type), "
                    + "INDEX idx_operation_logs_created (created_at), "
                    + "FOREIGN KEY (uuid) REFERENCES players(uuid) ON DELETE CASCADE)",
            "CREATE TABLE IF NOT EXISTS donation_transactions ("
                    + "id BIGINT AUTO_INCREMENT PRIMARY KEY, "
                    + "uuid VARCHAR(36) NOT NULL, "
                    + "item_id VARCHAR(64) NOT NULL, "
                    + "amount DECIMAL(10,2) NOT NULL, "
                    + "currency VARCHAR(8) NOT NULL DEFAULT 'RUB', "
                    + "payment_id VARCHAR(128), "
                    + "status VARCHAR(16) NOT NULL DEFAULT 'PENDING', "
                    + "created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP, "
                    + "completed_at DATETIME, "
                    + "UNIQUE KEY uq_donation_payment (payment_id), "
                    + "INDEX idx_donation_uuid (uuid), "
                    + "INDEX idx_donation_status (status), "
                    + "FOREIGN KEY (uuid) REFERENCES players(uuid) ON DELETE CASCADE)",
            "CREATE TABLE IF NOT EXISTS player_mastery ("
                    + "uuid VARCHAR(36) PRIMARY KEY, "
                    + "revives INT NOT NULL DEFAULT 0, "
                    + "supplies INT NOT NULL DEFAULT 0, "
                    + "squad_wins INT NOT NULL DEFAULT 0, "
                    + "updated_at BIGINT NOT NULL DEFAULT 0, "
                    + "FOREIGN KEY (uuid) REFERENCES players(uuid) ON DELETE CASCADE)",
            // открытия кейсов: аудит + идемпотентность (повтор request_id → тот же результат без списания)
            "CREATE TABLE IF NOT EXISTS case_openings ("
                    + "id BIGINT AUTO_INCREMENT PRIMARY KEY, "
                    + "request_id VARCHAR(36) NOT NULL, "
                    + "uuid VARCHAR(36) NOT NULL, "
                    + "case_id VARCHAR(64) NOT NULL, "
                    + "price INT NOT NULL, "
                    + "skin_id VARCHAR(64) NOT NULL, "
                    + "grade VARCHAR(16) NOT NULL, "
                    + "item_uuid VARCHAR(36) NOT NULL, "
                    + "roll DOUBLE NOT NULL, "
                    + "created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP, "
                    + "UNIQUE KEY uq_case_openings_request (request_id), "
                    + "INDEX idx_case_openings_uuid (uuid), "
                    + "INDEX idx_case_openings_grade (grade, created_at), "
                    + "FOREIGN KEY (uuid) REFERENCES players(uuid) ON DELETE CASCADE)",
            // порядковые номера экземпляров скина на весь сервер («#12»)
            "CREATE TABLE IF NOT EXISTS skin_serials ("
                    + "skin_id VARCHAR(64) PRIMARY KEY, "
                    + "next_serial INT NOT NULL DEFAULT 0)",
            // повтор запроса с тем же Idempotency-Key отдаёт сохранённый ответ (Idempotency): награды матча не задваиваются
            "CREATE TABLE IF NOT EXISTS api_idempotency ("
                    + "idem_key VARCHAR(200) PRIMARY KEY, "
                    + "status INT NOT NULL, "
                    + "body MEDIUMTEXT NOT NULL, "
                    + "created_at BIGINT NOT NULL, "
                    + "INDEX idx_idem_created (created_at))"
        };
    }

    /** Добавляет колонку, если её ещё нет (information_schema). Ошибки не роняют старт. */
    private static void migrateAddColumn(java.sql.Statement s, String table, String column, String alterSql) {
        try {
            String db = s.getConnection().getCatalog();
            try (var ps = s.getConnection().prepareStatement(
                    "SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = ? AND TABLE_NAME = ? AND COLUMN_NAME = ?")) {
                ps.setString(1, db);
                ps.setString(2, table);
                ps.setString(3, column);
                try (var rs = ps.executeQuery()) {
                    if (rs.next() && rs.getInt(1) == 0) {
                        s.execute(alterSql);
                    }
                }
            }
        } catch (Exception e) {
            log.warn("migrate column {}.{} failed: {}", table, column, e.getMessage());
        }
    }

    public static DataSource getDataSource() {
        return dataSource;
    }

    public static Connection getConnection() throws SQLException {
        return dataSource.getConnection();
    }

    /**
     * Откат транзакции в {@code catch}: ошибка самого отката (соединение порвалось) не затирает исходную, а
     * прикладывается к ней ({@code addSuppressed}). Без этого {@code rollback()} бросал своё исключение, и вызывающий
     * видел «connection closed» вместо настоящей причины.
     */
    public static void rollbackQuietly(Connection c, Exception cause) {
        if (c == null) return;
        try {
            c.rollback();
        } catch (SQLException e) {
            if (cause != null) cause.addSuppressed(e);
            else log.warn("Откат транзакции не удался", e);
        }
    }

    /**
     * Конец транзакции в {@code finally}: вернуть autocommit и всегда закрыть соединение. Раньше было
     * {@code setAutoCommit(true); close();} подряд — на порванном соединении первый вызов бросал, {@code close()} не
     * вызывался, и слот пула Hikari терялся навсегда (после poolSize таких сбоев core висел на getConnection).
     * Ошибки здесь только в лог: данные уже закоммичены или откачены, а исключение из {@code finally} затёрло бы
     * исходное.
     */
    public static void closeTx(Connection c) {
        if (c == null) return;
        try {
            c.setAutoCommit(true);
        } catch (SQLException e) {
            log.warn("autocommit не возвращён (соединение порвано?)", e);
        } finally {
            try {
                c.close();
            } catch (SQLException e) {
                log.warn("Соединение не закрыто", e);
            }
        }
    }

    public static void shutdown() {
        if (dataSource != null && !dataSource.isClosed()) {
            dataSource.close();
            log.info("Database pool shut down");
        }
    }

    /**
     * Ошибка идемпотентной миграции. «Уже есть» (дубль колонки/индекса/таблицы, нечего дропать) —
     * штатно при каждом старте, пишем в debug; остальное — warn. Раньше ~40 warn со стектрейсом
     * на каждый рестарт топили реальные ошибки.
     */
    private static void migrationFailed(Exception e) {
        if (e instanceof java.sql.SQLException sql) {
            int code = sql.getErrorCode();
            // 1050 table exists, 1060 dup column, 1061 dup key, 1091 can't drop, 1826 dup FK;
            // 1146 no such table — чистая БД: ALTER старых таблиц (sessions, player_reports, password_resets) идут до
            // их CREATE TABLE IF NOT EXISTS, а CREATE уже с полной схемой. Пропавший CREATE заметит свой catch
            if (code == 1050 || code == 1060 || code == 1061 || code == 1091 || code == 1146 || code == 1826) {
                log.debug("migration skipped: {}", sql.getMessage());
                return;
            }
        }
        log.warn("DatabaseManager.createTables: миграция не применена: {}", e.getMessage());
        SCHEMA_PROBLEMS.add(String.valueOf(e.getMessage()));
    }
}
