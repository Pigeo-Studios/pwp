-- «Баг или идея»: связь автора (tg:ник / ds:ник), время изменения и переписка.
-- core делает это сам при запуске (DatabaseManager); файл — для ручной установки.
ALTER TABLE player_feedback ADD COLUMN contact VARCHAR(48) NOT NULL DEFAULT '';
ALTER TABLE player_feedback ADD COLUMN updated_at BIGINT NOT NULL DEFAULT 0;

CREATE TABLE IF NOT EXISTS feedback_messages (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    feedback_id BIGINT NOT NULL,
    author_name VARCHAR(32) NOT NULL,
    staff TINYINT NOT NULL DEFAULT 0,
    text VARCHAR(300) NOT NULL DEFAULT '',
    status VARCHAR(8) NOT NULL DEFAULT '',
    created_at BIGINT NOT NULL,
    INDEX idx_feedback_messages (feedback_id, id)
);
