-- Пати в core (волна 3Б): одна книга на игру, лаунчер и сайт — снимок PartyBook (JSON, одна строка id = 1).
-- Core создаёт таблицу сам при старте (DatabaseManager); файл — для ручного импорта.
CREATE TABLE IF NOT EXISTS party_state (id INT PRIMARY KEY, data MEDIUMTEXT NOT NULL, updated_at BIGINT NOT NULL);
