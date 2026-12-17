package com.pwp.core.db;

/**
 * Таблицы кланов, турниров, друзей и настроек сообщества ({@code docs/SOCIAL_PLAN.md}): те же колонки, что в {@code sql/migration_add_clans.sql}, {@code migration_add_tournaments.sql} и
 * {@code sql/schema.sql}. Создаёт {@link DatabaseManager} при старте ({@code CREATE TABLE IF NOT EXISTS}, индексы внутри
 * CREATE). Распущенный клан не удаляется: {@code disbanded = 1}, {@code tag_key = NULL} (тег свободен, история цела).
 */
public final class SocialSchema {
    private SocialSchema() {}

    static String[] tables() {
        return new String[] {
            "CREATE TABLE IF NOT EXISTS clans ("
                    + "id BIGINT AUTO_INCREMENT PRIMARY KEY, "
                    + "tag VARCHAR(5) NOT NULL, "
                    + "tag_key VARCHAR(5) NULL, "
                    + "name VARCHAR(24) NOT NULL, "
                    + "description VARCHAR(200) NOT NULL DEFAULT '', "
                    + "leader_uuid VARCHAR(36) NOT NULL, "
                    + "recruiting TINYINT NOT NULL DEFAULT 1, "
                    + "created_at BIGINT NOT NULL, "
                    + "renamed_at BIGINT NOT NULL DEFAULT 0, "
                    + "pending_tag VARCHAR(5) NOT NULL DEFAULT '', "
                    + "pending_name VARCHAR(24) NOT NULL DEFAULT '', "
                    + "pending_at BIGINT NOT NULL DEFAULT 0, "
                    + "disbanded TINYINT NOT NULL DEFAULT 0, "
                    + "UNIQUE KEY uq_clans_tag_key (tag_key))",
            "CREATE TABLE IF NOT EXISTS clan_members ("
                    + "uuid VARCHAR(36) PRIMARY KEY, "
                    + "clan_id BIGINT NOT NULL, "
                    + "role VARCHAR(8) NOT NULL DEFAULT 'MEMBER', "
                    + "joined_at BIGINT NOT NULL, "
                    + "INDEX idx_clan_members_clan (clan_id))",
            // приглашение (клан → игрок) или заявка (игрок → клан); одна запись на пару клан+игрок
            "CREATE TABLE IF NOT EXISTS clan_requests ("
                    + "id BIGINT AUTO_INCREMENT PRIMARY KEY, "
                    + "clan_id BIGINT NOT NULL, "
                    + "uuid VARCHAR(36) NOT NULL, "
                    + "kind VARCHAR(8) NOT NULL, "
                    + "by_uuid VARCHAR(36) NOT NULL, "
                    + "created_at BIGINT NOT NULL, "
                    + "UNIQUE KEY uq_clan_requests (clan_id, uuid), "
                    + "INDEX idx_clan_requests_uuid (uuid))",
            // кулдаун смены клана: когда игрок последний раз вышел/был исключён
            // мут в чате клана (офицер+ над младшими, модерация — всегда)
            "CREATE TABLE IF NOT EXISTS clan_mutes ("
                    + "clan_id BIGINT NOT NULL, "
                    + "uuid VARCHAR(36) NOT NULL, "
                    + "until_at BIGINT NOT NULL, "
                    + "by_name VARCHAR(32) NOT NULL DEFAULT '', "
                    + "created_at BIGINT NOT NULL, "
                    + "PRIMARY KEY (clan_id, uuid))",
            "CREATE TABLE IF NOT EXISTS clan_cooldowns ("
                    + "uuid VARCHAR(36) PRIMARY KEY, "
                    + "left_at BIGINT NOT NULL)",
            // очки сезона: матч (ref = id матча) или турнир (ref = t<id>)
            "CREATE TABLE IF NOT EXISTS clan_points ("
                    + "id BIGINT AUTO_INCREMENT PRIMARY KEY, "
                    + "clan_id BIGINT NOT NULL, "
                    + "points INT NOT NULL, "
                    + "reason VARCHAR(12) NOT NULL, "
                    + "ref VARCHAR(32) NOT NULL DEFAULT '', "
                    + "created_at BIGINT NOT NULL, "
                    + "UNIQUE KEY uq_clan_points_ref (clan_id, reason, ref), "
                    + "INDEX idx_clan_points_time (clan_id, created_at))",
            "CREATE TABLE IF NOT EXISTS clan_chat ("
                    + "id BIGINT AUTO_INCREMENT PRIMARY KEY, "
                    + "clan_id BIGINT NOT NULL, "
                    + "uuid VARCHAR(36) NOT NULL, "
                    + "name VARCHAR(16) NOT NULL, "
                    + "text VARCHAR(200) NOT NULL, "
                    + "created_at BIGINT NOT NULL, "
                    + "INDEX idx_clan_chat (clan_id, id))",
            // журнал клана для страницы на сайте: создан, вступил, вышел, исключён, повышен, переименован…
            "CREATE TABLE IF NOT EXISTS clan_history ("
                    + "id BIGINT AUTO_INCREMENT PRIMARY KEY, "
                    + "clan_id BIGINT NOT NULL, "
                    + "kind VARCHAR(24) NOT NULL, "
                    + "actor VARCHAR(32) NOT NULL DEFAULT '', "
                    + "target VARCHAR(32) NOT NULL DEFAULT '', "
                    + "created_at BIGINT NOT NULL, "
                    + "INDEX idx_clan_history (clan_id, id))",
            // ── турниры: сетка не хранится — её считает Bracket из посева (seeds) и итогов матчей ──
            "CREATE TABLE IF NOT EXISTS tournaments ("
                    + "id BIGINT AUTO_INCREMENT PRIMARY KEY, "
                    + "title VARCHAR(48) NOT NULL, "
                    + "description VARCHAR(300) NOT NULL DEFAULT '', "
                    + "format VARCHAR(8) NOT NULL DEFAULT 'single', "
                    + "kind VARCHAR(8) NOT NULL DEFAULT 'clan', "
                    + "team_size INT NOT NULL DEFAULT 5, "
                    + "max_teams INT NOT NULL DEFAULT 16, "
                    + "map_name VARCHAR(48) NOT NULL DEFAULT '', "
                    + "mode VARCHAR(16) NOT NULL DEFAULT 'micro', "
                    + "starts_at BIGINT NOT NULL DEFAULT 0, "
                    + "status VARCHAR(12) NOT NULL DEFAULT 'DRAFT', "
                    + "seeds VARCHAR(1024) NOT NULL DEFAULT '', "
                    + "created_by VARCHAR(32) NOT NULL DEFAULT '', "
                    + "created_at BIGINT NOT NULL, "
                    + "updated_at BIGINT NOT NULL, "
                    + "INDEX idx_tournaments_status (status))",
            "CREATE TABLE IF NOT EXISTS tournament_teams ("
                    + "id BIGINT AUTO_INCREMENT PRIMARY KEY, "
                    + "tournament_id BIGINT NOT NULL, "
                    + "name VARCHAR(24) NOT NULL, "
                    + "clan_id BIGINT NOT NULL DEFAULT 0, "
                    + "captain_uuid VARCHAR(36) NOT NULL, "
                    + "code VARCHAR(8) NOT NULL DEFAULT '', "
                    + "created_at BIGINT NOT NULL, "
                    + "UNIQUE KEY uq_tournament_team_name (tournament_id, name), "
                    + "INDEX idx_tournament_teams (tournament_id))",
            "CREATE TABLE IF NOT EXISTS tournament_roster ("
                    + "tournament_id BIGINT NOT NULL, "
                    + "team_id BIGINT NOT NULL, "
                    + "uuid VARCHAR(36) NOT NULL, "
                    + "joined_at BIGINT NOT NULL, "
                    + "PRIMARY KEY (tournament_id, uuid), "
                    + "INDEX idx_tournament_roster_team (team_id))",
            // итог матча сетки (match_idx — индекс Bracket.Spec); state live — матч запущен лобби, done — сыгран
            "CREATE TABLE IF NOT EXISTS tournament_results ("
                    + "tournament_id BIGINT NOT NULL, "
                    + "match_idx INT NOT NULL, "
                    + "state VARCHAR(8) NOT NULL, "
                    + "winner BIGINT NOT NULL DEFAULT 0, "
                    + "server VARCHAR(64) NOT NULL DEFAULT '', "
                    + "by_name VARCHAR(32) NOT NULL DEFAULT '', "
                    + "updated_at BIGINT NOT NULL, "
                    + "PRIMARY KEY (tournament_id, match_idx))",
            // лента событий (сайт, боты): без uuid
            "CREATE TABLE IF NOT EXISTS tournament_events ("
                    + "id BIGINT AUTO_INCREMENT PRIMARY KEY, "
                    + "tournament_id BIGINT NOT NULL, "
                    + "kind VARCHAR(16) NOT NULL, "
                    + "text VARCHAR(200) NOT NULL DEFAULT '', "
                    + "created_at BIGINT NOT NULL, "
                    + "INDEX idx_tournament_events (tournament_id, id))",
            // ── «Соц-2» (docs/SOCIAL_PLAN.md §6) ──
            // настройки сообщества: только отличные от умолчания поля SocialConfig
            "CREATE TABLE IF NOT EXISTS social_config ("
                    + "k VARCHAR(64) PRIMARY KEY, "
                    + "v INT NOT NULL, "
                    + "updated_by VARCHAR(32) NOT NULL DEFAULT '', "
                    + "updated_at BIGINT NOT NULL)",
            // дружба — одна строка на пару (uuid_a < uuid_b, FriendRules.pair)
            "CREATE TABLE IF NOT EXISTS friend_pairs ("
                    + "uuid_a VARCHAR(36) NOT NULL, "
                    + "uuid_b VARCHAR(36) NOT NULL, "
                    + "since BIGINT NOT NULL, "
                    + "PRIMARY KEY (uuid_a, uuid_b), "
                    + "INDEX idx_friend_pairs_b (uuid_b))",
            "CREATE TABLE IF NOT EXISTS friend_requests ("
                    + "id BIGINT AUTO_INCREMENT PRIMARY KEY, "
                    + "from_uuid VARCHAR(36) NOT NULL, "
                    + "to_uuid VARCHAR(36) NOT NULL, "
                    + "created_at BIGINT NOT NULL, "
                    + "UNIQUE KEY uq_friend_requests (from_uuid, to_uuid), "
                    + "INDEX idx_friend_requests_to (to_uuid))",
            "CREATE TABLE IF NOT EXISTS player_blocks ("
                    + "uuid VARCHAR(36) NOT NULL, "
                    + "blocked_uuid VARCHAR(36) NOT NULL, "
                    + "created_at BIGINT NOT NULL, "
                    + "PRIMARY KEY (uuid, blocked_uuid), "
                    + "INDEX idx_player_blocks_blocked (blocked_uuid))",
            // личные сообщения друзей (FriendRules.DM_KEEP последних на пару)
            "CREATE TABLE IF NOT EXISTS direct_messages ("
                    + "id BIGINT AUTO_INCREMENT PRIMARY KEY, "
                    + "from_uuid VARCHAR(36) NOT NULL, "
                    + "to_uuid VARCHAR(36) NOT NULL, "
                    + "from_name VARCHAR(16) NOT NULL, "
                    + "text VARCHAR(200) NOT NULL, "
                    + "created_at BIGINT NOT NULL, "
                    + "INDEX idx_dm_to (to_uuid, id), "
                    + "INDEX idx_dm_pair (from_uuid, to_uuid, id))",
            // задания клана недели (ClanQuests): прогресс по виду
            "CREATE TABLE IF NOT EXISTS clan_quest_progress ("
                    + "clan_id BIGINT NOT NULL, "
                    + "week VARCHAR(10) NOT NULL, "
                    + "kind VARCHAR(16) NOT NULL, "
                    + "progress INT NOT NULL DEFAULT 0, "
                    + "done_at BIGINT NOT NULL DEFAULT 0, "
                    + "PRIMARY KEY (clan_id, week, kind))",
            // канал Discord клана (мост чата и лента): один канал — один клан
            "CREATE TABLE IF NOT EXISTS clan_discord ("
                    + "clan_id BIGINT PRIMARY KEY, "
                    + "guild_id VARCHAR(25) NOT NULL, "
                    + "channel_id VARCHAR(25) NOT NULL, "
                    + "linked_by VARCHAR(36) NOT NULL, "
                    + "linked_at BIGINT NOT NULL, "
                    + "UNIQUE KEY uq_clan_discord_channel (channel_id))",
            // вызовы клан на клан: принятый вызов — турнир на две команды (tournament_id)
            "CREATE TABLE IF NOT EXISTS clan_challenges ("
                    + "id BIGINT AUTO_INCREMENT PRIMARY KEY, "
                    + "from_clan BIGINT NOT NULL, "
                    + "to_clan BIGINT NOT NULL, "
                    + "team_size INT NOT NULL DEFAULT 5, "
                    + "status VARCHAR(10) NOT NULL DEFAULT 'PENDING', "
                    + "tournament_id BIGINT NOT NULL DEFAULT 0, "
                    + "created_by VARCHAR(36) NOT NULL, "
                    + "created_at BIGINT NOT NULL, "
                    + "decided_at BIGINT NOT NULL DEFAULT 0, "
                    + "INDEX idx_clan_challenges_from (from_clan, status), "
                    + "INDEX idx_clan_challenges_to (to_clan, status), "
                    + "INDEX idx_clan_challenges_t (tournament_id))",
            // активность бойцов (ClanActivity): засчитанный матч человека; хранится KEEP_MS, чистит ClanProgress
            "CREATE TABLE IF NOT EXISTS clan_member_matches ("
                    + "uuid VARCHAR(36) NOT NULL, "
                    + "match_id BIGINT NOT NULL, "
                    + "created_at BIGINT NOT NULL, "
                    + "PRIMARY KEY (uuid, match_id), "
                    + "INDEX idx_cmm_time (created_at))",
            // опыт клана с матчей за неделю (недельный потолок ClanLevels.weekMatchCap)
            "CREATE TABLE IF NOT EXISTS clan_week_xp ("
                    + "clan_id BIGINT NOT NULL, "
                    + "week VARCHAR(10) NOT NULL, "
                    + "match_xp INT NOT NULL DEFAULT 0, "
                    + "PRIMARY KEY (clan_id, week))",
            // контракт клана недели (ClanContracts): снимок активных на неделю, выбор, оплаченная ступень;
            // прогресс вариантов — в clan_quest_progress (kind = вид контракта)
            "CREATE TABLE IF NOT EXISTS clan_contracts ("
                    + "clan_id BIGINT NOT NULL, "
                    + "week VARCHAR(10) NOT NULL, "
                    + "active INT NOT NULL DEFAULT 0, "
                    + "kind VARCHAR(16) NOT NULL DEFAULT '', "
                    + "chosen_by VARCHAR(32) NOT NULL DEFAULT '', "
                    + "chosen_at BIGINT NOT NULL DEFAULT 0, "
                    + "paid TINYINT NOT NULL DEFAULT 0, "
                    + "PRIMARY KEY (clan_id, week))",
            // приватность игрока (Privacy.Settings.encode): нет строки — всё по умолчанию
            "CREATE TABLE IF NOT EXISTS player_privacy ("
                    + "uuid VARCHAR(36) PRIMARY KEY, "
                    + "settings VARCHAR(160) NOT NULL, "
                    + "updated_at BIGINT NOT NULL)"
        };
    }

    /** Новые колонки старых таблиц (повторный запуск — «колонка есть», пропускается). */
    static String[] migrations() {
        return new String[] {
            "ALTER TABLE clans ADD COLUMN xp BIGINT NOT NULL DEFAULT 0",
            "ALTER TABLE clans ADD COLUMN elo INT NOT NULL DEFAULT 1000",
            "ALTER TABLE clans ADD COLUMN tag_color INT NOT NULL DEFAULT 0",
            "ALTER TABLE clan_history ADD COLUMN detail VARCHAR(64) NOT NULL DEFAULT ''",
            "ALTER TABLE clan_chat ADD COLUMN source VARCHAR(8) NOT NULL DEFAULT ''",
            // виды событий вызовов длиннее 16 символов (challenge_accepted)
            "ALTER TABLE clan_history MODIFY COLUMN kind VARCHAR(24) NOT NULL",
            // управление кланом (docs/CLAN_ROLES_PLAN.md §5.2): объявление, набор, заморозка, автопередача главы
            "ALTER TABLE clans ADD COLUMN motd VARCHAR(200) NOT NULL DEFAULT ''",
            "ALTER TABLE clans ADD COLUMN motd_by VARCHAR(32) NOT NULL DEFAULT ''",
            "ALTER TABLE clans ADD COLUMN motd_at BIGINT NOT NULL DEFAULT 0",
            // -1 — не задано: набор берётся из старого recruiting (ClanJoinPolicy.of), UPDATE не нужен
            "ALTER TABLE clans ADD COLUMN join_policy TINYINT NOT NULL DEFAULT -1",
            "ALTER TABLE clans ADD COLUMN min_join_level INT NOT NULL DEFAULT 1",
            "ALTER TABLE clans ADD COLUMN frozen TINYINT NOT NULL DEFAULT 0",
            "ALTER TABLE clans ADD COLUMN frozen_reason VARCHAR(64) NOT NULL DEFAULT ''",
            "ALTER TABLE clans ADD COLUMN frozen_at BIGINT NOT NULL DEFAULT 0",
            "ALTER TABLE clans ADD COLUMN leader_warned_at BIGINT NOT NULL DEFAULT 0",
            "ALTER TABLE clan_requests ADD COLUMN message VARCHAR(80) NOT NULL DEFAULT ''",
            // вид клана (docs/CLAN_PARTY_STYLE_PLAN.md §4): TagStyle.encode и ClanEmblem.encode, пусто — как раньше
            "ALTER TABLE clans ADD COLUMN tag_style VARCHAR(40) NOT NULL DEFAULT ''",
            "ALTER TABLE clans ADD COLUMN emblem VARCHAR(40) NOT NULL DEFAULT ''",
            // откуда ЛС (волна 3Б): '' — игра, site — сайт, launcher — лаунчер
            "ALTER TABLE direct_messages ADD COLUMN source VARCHAR(8) NOT NULL DEFAULT ''",
            // приватность клана (Privacy.clanRoster): 0 — состав и события всем, 1 — только бойцам клана
            "ALTER TABLE clans ADD COLUMN roster_privacy TINYINT NOT NULL DEFAULT 0",
            // престиж после последнего уровня (ClanLevels.stars) и «вызов изменил рейтинг» (ChallengeRules.rated)
            "ALTER TABLE clans ADD COLUMN prestige_xp BIGINT NOT NULL DEFAULT 0",
            "ALTER TABLE clan_challenges ADD COLUMN rated TINYINT NOT NULL DEFAULT 0"
        };
    }
}
