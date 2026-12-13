-- Кто ведёт обращение: когда взял, кому передано выше и почему (pwp-logic TicketClaim; сайт и F6 — один путь core).
-- Core делает это сам при старте (DatabaseManager); файл — для ручного импорта (cmd /c "mysql ... < file.sql").
ALTER TABLE player_reports ADD COLUMN IF NOT EXISTS claimed_at BIGINT NOT NULL DEFAULT 0;
ALTER TABLE player_reports ADD COLUMN IF NOT EXISTS escalated_to VARCHAR(16) NOT NULL DEFAULT '';
ALTER TABLE player_reports ADD COLUMN IF NOT EXISTS escalate_reason VARCHAR(200) NOT NULL DEFAULT '';
