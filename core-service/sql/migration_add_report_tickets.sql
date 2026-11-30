-- Обращения игроков: жалобы и просьбы о помощи, склейка повторов, переписка и ответы игроку.
-- Core делает это сам при старте (DatabaseManager); файл — для ручного импорта (cmd /c "mysql ... < file.sql").
ALTER TABLE player_reports ADD COLUMN kind VARCHAR(8) NOT NULL DEFAULT 'report';
ALTER TABLE player_reports ADD COLUMN hits INT NOT NULL DEFAULT 1;
ALTER TABLE player_reports ADD COLUMN updated_at BIGINT NOT NULL DEFAULT 0;
ALTER TABLE player_reports ADD COLUMN claimed_by VARCHAR(32) NOT NULL DEFAULT '';
ALTER TABLE player_reports ADD COLUMN verdict VARCHAR(16) NOT NULL DEFAULT '';
ALTER TABLE player_reports ADD INDEX idx_reports_reporter (reporter_uuid, id);

CREATE TABLE IF NOT EXISTS report_messages (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  report_id BIGINT NOT NULL,
  author_name VARCHAR(32) NOT NULL,
  staff TINYINT NOT NULL DEFAULT 0,
  text VARCHAR(300) NOT NULL,
  created_at BIGINT NOT NULL,
  INDEX idx_report_messages (report_id, id)
);

CREATE TABLE IF NOT EXISTS player_inbox (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  uuid VARCHAR(36) NOT NULL,
  report_id BIGINT NOT NULL,
  kind VARCHAR(8) NOT NULL,
  subject VARCHAR(16) NOT NULL DEFAULT '',
  author VARCHAR(32) NOT NULL DEFAULT '',
  verdict VARCHAR(16) NOT NULL DEFAULT '',
  text VARCHAR(300) NOT NULL DEFAULT '',
  created_at BIGINT NOT NULL,
  delivered_at BIGINT NOT NULL DEFAULT 0,
  INDEX idx_inbox_wait (delivered_at, uuid)
);
