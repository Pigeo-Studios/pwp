-- Вид клана: стиль тега (TagStyle.encode: ЭФФЕКТ:цвет1:цвет2:РАМКА) и герб (ClanEmblem.encode: форма:символ:фон:цвет).
-- Пусто — как раньше (один цвет tag_color, герб по умолчанию). Core добавляет эти колонки сам при старте (SocialSchema).
ALTER TABLE clans ADD COLUMN tag_style VARCHAR(40) NOT NULL DEFAULT '';
ALTER TABLE clans ADD COLUMN emblem VARCHAR(40) NOT NULL DEFAULT '';
