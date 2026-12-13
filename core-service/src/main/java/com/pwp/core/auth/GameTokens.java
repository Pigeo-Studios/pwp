package com.pwp.core.auth;

import com.pwp.core.db.PlayerRepository;

/**
 * Игровой токен (волна 2): короткий токен только для входа в игру — его лаунчер отдаёт Minecraft в {@code --accessToken}
 * вместо токена всей сессии аккаунта. Выпускает {@code POST /api/v1/launcher/server-token} по сессии лаунчера, лежит в
 * {@code auth_tokens}; живёт сутки и продлевается каждым обращением authlib (вход, join при переходе лобби ↔ матч), но
 * не дольше 7 дней с выпуска. Пароль, «выйти везде» и восстановление гасят все игровые токены аккаунта.
 *
 * <p>Открывает только authlib ({@code AuthLibController}: authenticate/refresh/validate/join). Маршруты аккаунта,
 * лаунчера и кабинета ищут токен в {@code sessions} (HMAC-секрет сессии лаунчера) или веб-сессию по cookie — игрового
 * токена там нет, и подписи у его владельца нет.
 *
 * <p>Совместимость: старый лаунчер отдаёт игре токен сессии аккаунта — authlib принимает и его, пока
 * {@code config.json → account.gameTokenOnly} выключена (по умолчанию). Включённая — только игровой токен.
 */
public final class GameTokens {
    private GameTokens() {}

    /** Поиск uuid игрока по токену; null — не найден, истёк, отозван или игрок забанен. */
    public interface Lookup {
        String uuid(String token) throws Exception;
    }

    static volatile Lookup gameToken = PlayerRepository::findUuidByGameToken;
    static volatile Lookup accountToken = PlayerRepository::findUuidByAccessToken;
    private static volatile boolean gameTokenOnly;

    /** {@code account.gameTokenOnly}: true — authlib не принимает токен сессии аккаунта (старые лаунчеры не войдут). */
    public static void configure(boolean onlyGameTokens) {
        gameTokenOnly = onlyGameTokens;
    }

    public static boolean gameTokenOnly() {
        return gameTokenOnly;
    }

    /** uuid владельца токена для authlib: игровой токен, а пока настройка выключена — и токен сессии аккаунта. */
    public static String uuidFor(String token) throws Exception {
        if (token == null || token.isEmpty() || token.length() > 128) return null;
        String uuid = gameToken.uuid(token);
        if (uuid != null) return uuid;
        return gameTokenOnly ? null : accountToken.uuid(token);
    }
}
