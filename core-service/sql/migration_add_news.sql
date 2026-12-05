-- Новости (этап 17b). core создаёт таблицу сам при старте; этот файл — для ручной миграции.
CREATE TABLE IF NOT EXISTS news (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    title VARCHAR(120) NOT NULL,
    body TEXT NOT NULL,
    tag VARCHAR(24) NOT NULL DEFAULT 'news',
    image_url VARCHAR(255) NOT NULL DEFAULT '',
    pinned TINYINT NOT NULL DEFAULT 0,
    published TINYINT NOT NULL DEFAULT 1,
    notify_tg TINYINT NOT NULL DEFAULT 1,       -- разослать ботом в Telegram (bots/news_feed.py)
    notify_discord TINYINT NOT NULL DEFAULT 1,  -- и в Discord
    author VARCHAR(32) NOT NULL DEFAULT '',
    starts_at BIGINT NOT NULL DEFAULT 0,        -- начало ивента, мс (лаунчер: «Напомнить за 15 мин»), 0 — нет
    created_at BIGINT NOT NULL,
    updated_at BIGINT NOT NULL,
    publish_at BIGINT NOT NULL DEFAULT 0,       -- отложенная публикация: с этого момента видна в ленте и рассылается
    INDEX idx_news_feed (published, pinned, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Старые БД (до рассылки ботами): core добавит колонки сам при старте; вручную —
-- ALTER TABLE news ADD COLUMN notify_tg TINYINT NOT NULL DEFAULT 1 AFTER published;
-- ALTER TABLE news ADD COLUMN notify_discord TINYINT NOT NULL DEFAULT 1 AFTER notify_tg;
-- ALTER TABLE news ADD COLUMN starts_at BIGINT NOT NULL DEFAULT 0 AFTER author;
-- ALTER TABLE news ADD COLUMN publish_at BIGINT NOT NULL DEFAULT 0 AFTER updated_at;
-- UPDATE news SET publish_at = created_at WHERE publish_at = 0;
