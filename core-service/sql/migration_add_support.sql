-- «Поддержка PWP» (docs/SUPPORT.md): статус игрока (срок «до» каждой из трёх ступеней, стаж в месяцах, согласие на стену благодарности) и цель
-- сбора на сервер по месяцам (суммы в центах). core создаёт это сам при старте (SupportRepository.tables); файл — для
-- ручной развёртки. Колонка players.donate_tier больше не читается и не удаляется (данные — только с «ок» владельца).
-- Импорт: cmd /c "mysql … < migration_add_support.sql"

CREATE TABLE IF NOT EXISTS player_support (
    uuid VARCHAR(36) PRIMARY KEY,
    until_1 BIGINT NOT NULL DEFAULT 0,
    until_2 BIGINT NOT NULL DEFAULT 0,
    until_3 BIGINT NOT NULL DEFAULT 0,
    months INT NOT NULL DEFAULT 0,
    on_wall TINYINT NOT NULL DEFAULT 0,
    updated_at BIGINT NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS support_goal (
    month CHAR(7) PRIMARY KEY,
    target_cents BIGINT NOT NULL DEFAULT 0,
    raised_cents BIGINT NOT NULL DEFAULT 0,
    reward VARCHAR(64) NOT NULL DEFAULT '',
    updated_at BIGINT NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS support_config (
    k VARCHAR(32) PRIMARY KEY,
    v INT NOT NULL DEFAULT 0,
    updated_by VARCHAR(32) NOT NULL DEFAULT '',
    updated_at BIGINT NOT NULL DEFAULT 0
);
