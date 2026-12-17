package com.pwp.api.security;

/**
 * Уровень доверия аккаунта — одно правило для core и мода (решение владельца 13.12.2026, docs/LAUNCH_PROGRAM.md):
 * один человек — один аккаунт; Telegram при регистрации необязателен, но привязка 1 к 1 (проверяет core, исключение
 * для альтов владельца/админов — {@link TelegramShare}; игрок сам не отвязывает) делает аккаунт <b>проверенным</b>. Без Telegram — <b>непроверенный</b>: играет во всё и
 * зарабатывает как все, но без того, что альтами можно накрутить или чем можно навредить другим.
 */
public final class AccountTrust {
    private AccountTrust() {}

    public enum Level {
        UNVERIFIED,
        VERIFIED
    }

    /** Что доступно только проверенному. */
    public enum Feature {
        /** Код входа приходит в Telegram — без него 2FA нечем слать. */
        TWOFA,
        /** Создать клан (вступить можно и непроверенному). */
        CREATE_CLAN,
        /** Попасть в состав команды турнира. */
        TOURNAMENT,
        /** Получить роль персонала. */
        STAFF_ROLE,
        /** Показываться в топах и рекордах сайта и игры (статистика копится и откроется после привязки). */
        LEADERBOARDS
    }

    /**
     * Разовая награда за подтверждение (Coins; недельное задание — 100): один раз на аккаунт, отвязка и новая привязка
     * второй раз не дают. Аккаунты, заведённые через бота, получают её при регистрации.
     */
    public static final long LINK_REWARD_COINS = 250;

    /** Код отказа (core отдаёт его клиенту; игре, сайту и лаунчеру — текст с подсказкой «подтвердите в Telegram»). */
    public static final String NOT_VERIFIED = "account_not_verified";

    public static Level of(boolean telegramLinked) {
        return telegramLinked ? Level.VERIFIED : Level.UNVERIFIED;
    }

    public static boolean allows(Level level, Feature feature) {
        return level == Level.VERIFIED;
    }

    /** null — можно, иначе {@link #NOT_VERIFIED}. */
    public static String deny(boolean telegramLinked, Feature feature) {
        return allows(of(telegramLinked), feature) ? null : NOT_VERIFIED;
    }
}
