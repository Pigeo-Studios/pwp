-- Этап 8 беты: косметика без продаж за деньги. core создаёт это сам при старте (DatabaseManager.cosmeticTables),
-- файл — для ручного применения к старой БД. Данные не трогаются.
CREATE TABLE IF NOT EXISTS player_mastery (
    uuid VARCHAR(36) PRIMARY KEY,
    revives INT NOT NULL DEFAULT 0,
    supplies INT NOT NULL DEFAULT 0,
    squad_wins INT NOT NULL DEFAULT 0,
    updated_at BIGINT NOT NULL DEFAULT 0,
    FOREIGN KEY (uuid) REFERENCES players(uuid) ON DELETE CASCADE
);

-- номер платежа уникален (NULL можно много); ошибка 1061 «Duplicate key name» — уже применено
ALTER TABLE donation_transactions ADD UNIQUE KEY uq_donation_payment (payment_id);
